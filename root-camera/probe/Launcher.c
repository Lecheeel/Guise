#define _GNU_SOURCE
#include <dlfcn.h>
#include <grp.h>
#include <sched.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <sys/mount.h>
#include <sys/resource.h>
#include <unistd.h>

static int report(const char* action) {
    perror(action);
    return EXIT_FAILURE;
}

int main(int argc, char** argv) {
    if (argc != 2 || (strcmp(argv[1], "--check-mount") != 0 && strcmp(argv[1], "--camera") != 0)) {
        return EXIT_FAILURE;
    }
    if (geteuid() != 0) return EXIT_FAILURE;
    if (unshare(CLONE_NEWNS) != 0) return report("unshare mount namespace");
    if (mount(NULL, "/", NULL, MS_REC | MS_PRIVATE, NULL) != 0) return report("private mounts");
    // This alias is visible only in the probe process' private mount namespace.
    const char* source = "/data/local/tmp/guise-camera-load/upper/libguise_camera_diag.so";
    const char* library = "/system/lib64/libwebviewchromium_loader.so";
    if (mount(source, library, NULL, MS_BIND, NULL) != 0) return report("bind diagnostic library");
    if (access(library, R_OK) != 0 || setenv("LD_PRELOAD", library, 1) != 0) {
        return report("configure diagnostic extension");
    }
    if (strcmp(argv[1], "--check-mount") == 0) {
        execl("/system/bin/true", "true", (char*)NULL);
        return report("exec namespace diagnostic");
    }

    void* selinux = dlopen("libselinux.so", RTLD_NOW);
    if (selinux == NULL) {
        fprintf(stderr, "libselinux: %s\n", dlerror());
        return EXIT_FAILURE;
    }
    int (*set_exec_context)(const char*) = dlsym(selinux, "setexeccon");
    if (set_exec_context == NULL) {
        fprintf(stderr, "setexeccon: %s\n", dlerror());
        return EXIT_FAILURE;
    }
    if (set_exec_context("u:r:cameraserver:s0") != 0) return report("set camera service context");

    const gid_t groups[] = {1004, 1006, 1026, 3009};
    const struct rlimit realtime = {10, 10};
    if (setrlimit(RLIMIT_RTPRIO, &realtime) != 0 ||
            setgroups(sizeof(groups) / sizeof(groups[0]), groups) != 0 ||
            setgid(1005) != 0 || setuid(1047) != 0) {
        return report("set camera service credentials");
    }
    execl("/system/bin/cameraserver", "cameraserver", (char*)NULL);
    return report("exec diagnostic camera service");
}
