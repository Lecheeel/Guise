#define _GNU_SOURCE
#include <dlfcn.h>
#include <errno.h>
#include <fcntl.h>
#include <grp.h>
#include <sched.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <sys/mount.h>
#include <sys/resource.h>
#include <sys/xattr.h>
#include <unistd.h>

static int report(const char* action) {
    perror(action);
    return EXIT_FAILURE;
}

static int mount_file(const char* source, const char* destination) {
    const int placeholder = open(destination, O_CREAT | O_EXCL | O_CLOEXEC, 0644);
    if (placeholder < 0) return -1;
    close(placeholder);
    return mount(source, destination, NULL, MS_BIND, NULL);
}

int main(int argc, char** argv) {
    if (argc != 2 || (strcmp(argv[1], "--check-mount") != 0 && strcmp(argv[1], "--camera") != 0)) {
        return EXIT_FAILURE;
    }
    if (geteuid() != 0) return EXIT_FAILURE;
    if (unshare(CLONE_NEWNS) != 0) return report("unshare mount namespace");
    if (mount(NULL, "/", NULL, MS_REC | MS_PRIVATE, NULL) != 0) return report("private mounts");
    // This directory contains one original library on the supported K50 build.
    // Keep that file available and add the two probe files in the private namespace.
    const char* directory = "/system/lib64/drm";
    const char* platform_library = "/system/lib64/drm/libfwdlockengine.so";
    const int platform_fd = open(platform_library, O_RDONLY | O_CLOEXEC | O_NOFOLLOW);
    if (platform_fd < 0) return report("open platform DRM library");
    if (mount("tmpfs", directory, "tmpfs", MS_NOSUID | MS_NODEV, "size=1m,mode=0755") != 0) {
        return report("mount private probe files");
    }
    const char label[] = "u:object_r:system_lib_file:s0";
    if (setxattr(directory, "security.selinux", label, sizeof(label), 0) != 0) {
        return report("label private probe directory");
    }
    char platform_path[64];
    snprintf(platform_path, sizeof(platform_path), "/proc/self/fd/%d", platform_fd);
    if (mount_file(platform_path, platform_library) != 0) return report("retain platform DRM library");
    close(platform_fd);

    const char* source = "/data/local/tmp/guise-camera-load/upper/libguise_camera_diag.so";
    const char* library = "/system/lib64/drm/libguise_camera_diag.so";
    if (mount_file(source, library) != 0) return report("bind diagnostic library");
    const char* frames = "/data/local/tmp/guise-camera-load/upper/frames.gvc";
    if (access(frames, F_OK) == 0) {
        if (mount_file(frames, "/system/lib64/drm/frames.gvc") != 0) return report("bind frame source");
    } else if (errno != ENOENT) {
        return report("find frame source");
    }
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
