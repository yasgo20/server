package io.github.yassir.freemcserver.web

import io.github.yassir.freemcserver.data.prefs.AppPreferences
import io.github.yassir.freemcserver.data.repo.ServerRepository
import io.github.yassir.freemcserver.service.ProcessManager
import io.github.yassir.freemcserver.util.CryptoStore
import io.github.yassir.freemcserver.util.NetworkUtils
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.call
import io.ktor.server.application.install
import io.ktor.server.cio.CIO
import io.ktor.server.cio.CIOApplicationEngine
import io.ktor.server.engine.ApplicationEngine
import io.ktor.server.engine.embeddedServer
import io.ktor.server.request.receiveText
import io.ktor.server.response.respondText
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.routing.routing
import io.ktor.server.websocket.WebSockets
import io.ktor.server.websocket.webSocket
import io.ktor.websocket.Frame
import io.ktor.websocket.close
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.util.concurrent.ConcurrentHashMap

/**
 * Embedded Ktor CIO Web Dashboard (disabled by default).
 * Serves a password-protected LAN control panel on http://<phone-ip>:<port>.
 */
class WebDashboardServer(
    private val repo: ServerRepository,
    private val prefs: AppPreferences,
    private val processManager: ProcessManager,
    private val onStartServer: (String) -> Unit,
    private val onStopServer: (String) -> Unit
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var engine: ApplicationEngine? = null
    private val validTokens = ConcurrentHashMap.newKeySet<String>()
    private val json = Json { encodeDefaults = true }

    @Serializable
    private data class WebServerDto(
        val id: String,
        val name: String,
        val type: String,
        val version: String,
        val state: String,
        val players: List<String>,
        val cpu: Float,
        val ramMb: Int,
        val tps: Float,
        val tempC: Float
    )

    val isRunning: Boolean
        get() = engine != null

    fun start(port: Int) {
        stop()
        scope.launch {
            runCatching {
                val srv = embeddedServer(CIO, port = port, host = "0.0.0.0") {
                    install(WebSockets)
                    routing {
                        get("/") {
                            call.respondText(DASHBOARD_HTML, ContentType.Text.Html)
                        }
                        get("/status") {
                            val settings = prefs.current()
                            if (!settings.statusPageEnabled) {
                                call.respondText("Public status page is disabled.", status = HttpStatusCode.NotFound)
                                return@get
                            }
                            call.respondText(buildPublicStatusHtml(), ContentType.Text.Html)
                        }
                        post("/api/login") {
                            val pass = call.receiveText().trim()
                            val settings = prefs.current()
                            if (settings.webDashboardPasswordHash.isBlank() ||
                                CryptoStore.verifyPassword(pass, settings.webDashboardPasswordHash)
                            ) {
                                val token = NetworkUtils.generateRandomSecret(32)
                                validTokens.add(token)
                                call.respondText(token, ContentType.Text.Plain)
                            } else {
                                call.respondText("Invalid password", status = HttpStatusCode.Unauthorized)
                            }
                        }
                        get("/api/servers") {
                            if (!isAuthorized(call.request.headers["Authorization"])) {
                                call.respondText("Unauthorized", status = HttpStatusCode.Unauthorized)
                                return@get
                            }
                            val servers = repo.getAllServers()
                            val snapshot = processManager.runtimes.value
                            val list = servers.map { s ->
                                val rt = snapshot[s.id]
                                WebServerDto(
                                    id = s.id,
                                    name = s.name,
                                    type = s.type.displayName,
                                    version = s.mcVersion,
                                    state = (rt?.state ?: io.github.yassir.freemcserver.data.model.ServerState.STOPPED).name,
                                    players = rt?.onlinePlayers?.toList().orEmpty(),
                                    cpu = rt?.cpuPercent ?: 0f,
                                    ramMb = rt?.ramMb ?: 0,
                                    tps = rt?.tps ?: 20f,
                                    tempC = rt?.batteryTempC ?: 0f
                                )
                            }
                            call.respondText(json.encodeToString(list), ContentType.Application.Json)
                        }
                        get("/api/logs/{id}") {
                            if (!isAuthorized(call.request.headers["Authorization"])) {
                                call.respondText("Unauthorized", status = HttpStatusCode.Unauthorized)
                                return@get
                            }
                            val id = call.parameters["id"].orEmpty()
                            val logs = processManager.runtimes.value[id]?.logs?.takeLast(200).orEmpty()
                            call.respondText(json.encodeToString(logs), ContentType.Application.Json)
                        }
                        post("/api/server/{id}/start") {
                            if (!isAuthorized(call.request.headers["Authorization"])) {
                                call.respondText("Unauthorized", status = HttpStatusCode.Unauthorized)
                                return@post
                            }
                            val id = call.parameters["id"].orEmpty()
                            onStartServer(id)
                            call.respondText("OK")
                        }
                        post("/api/server/{id}/stop") {
                            if (!isAuthorized(call.request.headers["Authorization"])) {
                                call.respondText("Unauthorized", status = HttpStatusCode.Unauthorized)
                                return@post
                            }
                            val id = call.parameters["id"].orEmpty()
                            onStopServer(id)
                            call.respondText("OK")
                        }
                        post("/api/server/{id}/command") {
                            if (!isAuthorized(call.request.headers["Authorization"])) {
                                call.respondText("Unauthorized", status = HttpStatusCode.Unauthorized)
                                return@post
                            }
                            val id = call.parameters["id"].orEmpty()
                            val cmd = call.receiveText().trim()
                            if (cmd.isNotEmpty()) {
                                processManager.sendCommand(id, cmd)
                            }
                            call.respondText("OK")
                        }
                        webSocket("/ws/console/{id}") {
                            val token = call.request.queryParameters["token"]
                            if (!validTokens.contains(token)) {
                                close()
                                return@webSocket
                            }
                            val id = call.parameters["id"].orEmpty()
                            var lastCount = 0
                            while (isActive) {
                                val logs = processManager.runtimes.value[id]?.logs.orEmpty()
                                if (logs.size > lastCount) {
                                    logs.subList(lastCount, logs.size).forEach { line ->
                                        send(Frame.Text(line))
                                    }
                                    lastCount = logs.size
                                }
                                delay(500)
                            }
                        }
                    }
                }
                engine = srv
                srv.start(wait = false)
            }
        }
    }

    fun stop() {
        engine?.stop(500, 1000)
        engine = null
        validTokens.clear()
    }

    private suspend fun buildPublicStatusHtml(): String {
        val servers = repo.getAllServers()
        val snapshot = processManager.runtimes.value
        val lanIp = NetworkUtils.getLocalIpv4Address()
        val cards = if (servers.isEmpty()) {
            "<p>No servers hosted yet.</p>"
        } else {
            servers.joinToString("") { s ->
                val dir = java.io.File(s.folderPath)
                val props = io.github.yassir.freemcserver.server.ServerPropertiesManager.readProperties(dir)
                val motd = (props["motd"] ?: s.name)
                    .replace("&", "&amp;")
                    .replace("<", "&lt;")
                    .replace(">", "&gt;")
                val maxPlayers = props["max-players"] ?: "20"
                val rt = snapshot[s.id]
                val stateName = (rt?.state ?: io.github.yassir.freemcserver.data.model.ServerState.STOPPED).name
                val onlineCount = rt?.onlinePlayers?.size ?: 0
                val safeName = s.name.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
                val bedrockLine = if (s.bedrockEnabled) "<br>Bedrock UDP: <code>$lanIp:${s.bedrockPort}</code>" else ""
                """
                <div class="card">
                  <b>$safeName</b> <span class="badge">$stateName</span>
                  <p>$motd</p>
                  <p>Version: ${s.type.displayName} ${s.mcVersion} &bull; Players: $onlineCount / $maxPlayers</p>
                  <p>Java Address: <code>$lanIp:${s.port}</code>$bedrockLine</p>
                </div>
                """.trimIndent()
            }
        }
        return """<!doctype html>
<html>
<head>
<meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1">
<meta http-equiv="refresh" content="15">
<title>BlockHost Server Status</title>
<style>
body{font-family:system-ui,sans-serif;background:#0f172a;color:#e2e8f0;margin:0;padding:20px;max-width:720px;margin-inline:auto}
.card{background:#1e293b;border-radius:14px;padding:16px;margin-bottom:14px}
.badge{background:#10b981;color:#052e16;border-radius:999px;padding:3px 10px;font-size:12px;font-weight:700;margin-left:8px}
code{background:#020617;padding:3px 8px;border-radius:6px}
</style>
</head>
<body>
<h2>BlockHost Status</h2>
$cards
</body>
</html>"""
    }

    private fun isAuthorized(authHeader: String?): Boolean {
        val token = authHeader?.removePrefix("Bearer ")?.trim() ?: return false
        return token in validTokens
    }

    companion object {
        private const val DASHBOARD_HTML = """<!doctype html>
<html>
<head>
<meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1">
<title>BlockHost Dashboard</title>
<style>
body{font-family:system-ui,sans-serif;background:#0f172a;color:#e2e8f0;margin:0;padding:16px}
.card{background:#1e293b;border-radius:12px;padding:16px;margin-bottom:14px}
button{background:#10b981;color:#052e16;border:0;border-radius:8px;padding:8px 14px;font-weight:700;cursor:pointer;margin-right:8px}
button.stop{background:#ef4444;color:#fff}
input{background:#0f172a;color:#f8fafc;border:1px solid #334155;border-radius:8px;padding:8px}
pre{background:#020617;padding:12px;border-radius:8px;max-height:320px;overflow:auto;font-size:12px}
</style>
</head>
<body>
<h2>BlockHost Web Dashboard</h2>
<div id="loginBox" class="card">
  <input id="pw" type="password" placeholder="Dashboard password">
  <button onclick="login()">Unlock</button>
</div>
<div id="app" style="display:none">
  <div id="servers"></div>
  <div class="card">
    <h3 id="consoleTitle">Console</h3>
    <pre id="logs"></pre>
    <input id="cmd" placeholder="Enter command..." style="width:70%">
    <button onclick="sendCmd()">Send</button>
  </div>
</div>
<script>
let token='', activeId='';
async function login(){
  const r=await fetch('/api/login',{method:'POST',body:document.getElementById('pw').value});
  if(!r.ok){alert('Wrong password');return;}
  token=await r.text();
  document.getElementById('loginBox').style.display='none';
  document.getElementById('app').style.display='block';
  refresh(); setInterval(refresh,3000);
}
async function refresh(){
  const r=await fetch('/api/servers',{headers:{Authorization:'Bearer '+token}});
  const list=await r.json();
  if(!activeId && list.length) activeId=list[0].id;
  document.getElementById('servers').innerHTML=list.map(s=>
    '<div class="card"><b>'+s.name+'</b> ('+s.type+' '+s.version+') — <span>'+s.state+'</span><br>'+
    'RAM: '+s.ramMb+' MB | CPU: '+s.cpu.toFixed(1)+'% | TPS: '+s.tps.toFixed(1)+' | Temp: '+s.tempC.toFixed(1)+'C | Players: '+s.players.join(', ')+'<br><br>'+
    '<button onclick="act(\''+s.id+'\',\'start\')">Start</button>'+
    '<button class="stop" onclick="act(\''+s.id+'\',\'stop\')">Stop</button>'+
    '<button onclick="selectSrv(\''+s.id+'\',\''+s.name+'\')">Console</button></div>'
  ).join('');
  if(activeId){
    const lr=await fetch('/api/logs/'+activeId,{headers:{Authorization:'Bearer '+token}});
    const lines=await lr.json();
    const pre=document.getElementById('logs');
    pre.textContent=lines.join('\n'); pre.scrollTop=pre.scrollHeight;
  }
}
function selectSrv(id,name){activeId=id;document.getElementById('consoleTitle').textContent='Console: '+name;refresh();}
async function act(id,a){await fetch('/api/server/'+id+'/'+a,{method:'POST',headers:{Authorization:'Bearer '+token}});refresh();}
async function sendCmd(){
  const c=document.getElementById('cmd');if(!activeId||!c.value)return;
  await fetch('/api/server/'+activeId+'/command',{method:'POST',headers:{Authorization:'Bearer '+token},body:c.value});
  c.value=''; refresh();
}
</script>
</body>
</html>"""
    }
}
