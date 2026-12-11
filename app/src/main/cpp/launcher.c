#include <dlfcn.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <unistd.h>

typedef int (*JLI_Launch_t)(
    int argc,
    char **argv,
    int jargc,
    const char **jargv,
    int appclassc,
    const char **appclassv,
    const char *fullversion,
    const char *dotversion,
    const char *pname,
    const char *lname,
    int javaargs,
    int cpwildcard,
    int javaw,
    int ergo
);

static void *try_open_jli(const char *java_home) {
    const char *candidates[] = {
        "%s/lib/libjli.so",
        "%s/lib/jli/libjli.so",
        "%s/lib/aarch64/jli/libjli.so",
        "%s/lib/aarch64/libjli.so",
        "%s/jre/lib/aarch64/jli/libjli.so"
    };
    char path[1024];
    size_t count = sizeof(candidates) / sizeof(candidates[0]);
    for (size_t i = 0; i < count; i++) {
        snprintf(path, sizeof(path), candidates[i], java_home);
        if (access(path, R_OK) == 0) {
            void *handle = dlopen(path, RTLD_NOW | RTLD_GLOBAL);
            if (handle != NULL) {
                return handle;
            }
            fprintf(stderr, "BlockHost launcher: dlopen failed for %s: %s\n", path, dlerror());
        }
    }
    return NULL;
}

int main(int argc, char **argv) {
    const char *java_home = getenv("JAVA_HOME");
    if (java_home == NULL || strlen(java_home) == 0) {
        fprintf(stderr, "BlockHost launcher: JAVA_HOME environment variable is not set.\n");
        return 10;
    }

    void *jli_handle = try_open_jli(java_home);
    if (jli_handle == NULL) {
        fprintf(stderr, "BlockHost launcher: could not locate or load libjli.so under JAVA_HOME=%s\n", java_home);
        return 11;
    }

    JLI_Launch_t jli_launch = (JLI_Launch_t) dlsym(jli_handle, "JLI_Launch");
    if (jli_launch == NULL) {
        fprintf(stderr, "BlockHost launcher: JLI_Launch symbol missing in libjli.so: %s\n", dlerror());
        dlclose(jli_handle);
        return 12;
    }

    /* Call JLI_Launch with the process argv as if invoked as 'java' */
    int rc = jli_launch(
        argc,
        argv,
        0, NULL,
        0, NULL,
        "",
        "",
        "java",
        "java",
        0,
        0,
        0,
        0
    );

    dlclose(jli_handle);
    return rc;
}
