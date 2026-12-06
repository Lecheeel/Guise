#define _GNU_SOURCE
#include "LiveFrames.h"

#include <dlfcn.h>
#include <errno.h>
#include <fcntl.h>
#include <grp.h>
#include <poll.h>
#include <sched.h>
#include <signal.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <sys/mount.h>
#include <sys/prctl.h>
#include <sys/resource.h>
#include <sys/stat.h>
#include <sys/wait.h>
#include <sys/xattr.h>
#include <unistd.h>

static const char library_label[] = "u:object_r:system_lib_file:s0";
static volatile sig_atomic_t stop_requested;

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

static int prepare_namespace(const char* source, int probe) {
    if (unshare(CLONE_NEWNS) != 0) return report("unshare mount namespace");
    if (mount(NULL, "/", NULL, MS_REC | MS_PRIVATE, NULL) != 0) return report("private mounts");
    // This directory contains one original library on the supported K50 build.
    // Keep that file available and add the two probe files in the private namespace.
    const char* directory = "/system/lib64/drm";
    const char* platform_library = "/system/lib64/drm/libfwdlockengine.so";
    const int platform_fd = open(platform_library, O_RDONLY | O_CLOEXEC | O_NOFOLLOW);
    if (platform_fd < 0) return report("open platform DRM library");
    if (mount("tmpfs", directory, "tmpfs", MS_NOSUID | MS_NODEV, "size=48m,mode=0755") != 0) {
        return report("mount private probe files");
    }
    if (setxattr(directory, "security.selinux", library_label, sizeof(library_label), 0) != 0) {
        return report("label private probe directory");
    }
    char platform_path[64];
    snprintf(platform_path, sizeof(platform_path), "/proc/self/fd/%d", platform_fd);
    if (mount_file(platform_path, platform_library) != 0) return report("retain platform DRM library");
    close(platform_fd);

    const char* library = "/system/lib64/drm/libguise_camera_diag.so";
    if (mount_file(source, library) != 0) return report("bind diagnostic library");
    const char* frames = "/data/local/tmp/guise-camera-load/upper/frames.gvc";
    if (probe && access(frames, F_OK) == 0) {
        if (mount_file(frames, "/system/lib64/drm/frames.gvc") != 0) return report("bind frame source");
    } else if (probe && errno != ENOENT) {
        return report("find frame source");
    }
    if (access(library, R_OK) != 0 || setenv("LD_PRELOAD", library, 1) != 0) {
        return report("configure diagnostic extension");
    }
    return EXIT_SUCCESS;
}

static int launch_camera(pid_t supervisor) {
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
    if (supervisor != 0 &&
            (prctl(PR_SET_PDEATHSIG, SIGTERM) != 0 || getppid() != supervisor)) {
        return report("attach camera service to supervisor");
    }
    execl("/system/bin/cameraserver", "cameraserver", (char*)NULL);
    return report("exec diagnostic camera service");
}

static void stop_session(int signal_number) {
    (void)signal_number;
    stop_requested = 1;
}

static int write_all(int fd, const void* data, size_t size) {
    const char* bytes = data;
    while (size != 0) {
        const ssize_t written = write(fd, bytes, size);
        if (written <= 0) return -1;
        bytes += written;
        size -= (size_t)written;
    }
    return 0;
}

static int publish_frame(const struct GuiseLiveFrameHeader* header, const void* data, size_t size) {
    const int fd = open(GUISE_LIVE_FRAME_NEXT, O_WRONLY | O_CREAT | O_EXCL | O_CLOEXEC, 0444);
    if (fd < 0) return -1;
    int status = write_all(fd, header, sizeof(*header));
    if (status == 0) status = write_all(fd, data, size);
    if (status == 0) status = fchmod(fd, 0444);
    if (status == 0) status = fsetxattr(fd, "security.selinux", library_label, sizeof(library_label), 0);
    close(fd);
    if (status == 0) status = rename(GUISE_LIVE_FRAME_NEXT, GUISE_LIVE_FRAME_PATH);
    if (status != 0) unlink(GUISE_LIVE_FRAME_NEXT);
    return status;
}

static int publish_target(const char* package, const char* uid) {
    const int fd = open(GUISE_TARGET_PATH, O_WRONLY | O_CREAT | O_EXCL | O_CLOEXEC, 0444);
    if (fd < 0) return -1;
    const int status = dprintf(fd, "%s %s\n", package, uid) < 0 ||
            fchmod(fd, 0444) != 0 ||
            fsetxattr(fd, "security.selinux", library_label, sizeof(library_label), 0) != 0;
    close(fd);
    return status == 0 ? 0 : -1;
}

static void terminate_camera(pid_t child) {
    kill(child, SIGTERM);
    for (int i = 0; i < 20; ++i) {
        if (waitpid(child, NULL, WNOHANG) != 0) return;
        usleep(50000);
    }
    kill(child, SIGKILL);
    while (waitpid(child, NULL, 0) < 0 && errno == EINTR) {}
}

static int camera_ready(void) {
    FILE* status = popen("/system/bin/service check media.camera", "r");
    if (status == NULL) return 0;
    char line[128];
    const int ready = fgets(line, sizeof(line), status) != NULL && strstr(line, ": found") != NULL;
    pclose(status);
    return ready;
}

static int supervise(int media, int video) {
    struct GuiseLiveFrameHeader header = {};
    size_t header_bytes = 0;
    size_t size = 0;
    char* frame = NULL;
    int input_fd = media ? 3 : -1;
    struct sigaction action = {.sa_handler = stop_session};
    sigemptyset(&action.sa_mask);
    sigaction(SIGTERM, &action, NULL);
    sigaction(SIGINT, &action, NULL);
    sigaction(SIGHUP, &action, NULL);
    signal(SIGPIPE, SIG_IGN);

    pid_t camera = 0;
    int announced = 0;
    size_t received = 0;
    int result = EXIT_SUCCESS;
    while (!stop_requested) {
        if (camera == 0 && (!media || (size != 0 && received == size))) {
            if (size != 0 && publish_frame(&header, frame, size) != 0) {
                result = report("publish initial camera frame");
                break;
            }
            const pid_t self = getpid();
            const pid_t child = fork();
            if (child < 0) {
                result = report("fork camera service");
                break;
            }
            if (child == 0) {
                signal(SIGTERM, SIG_DFL);
                signal(SIGINT, SIG_DFL);
                signal(SIGHUP, SIG_DFL);
                signal(SIGPIPE, SIG_DFL);
                close(STDIN_FILENO);
                close(3);
                _exit(launch_camera(self));
            }
            camera = child;
            unsetenv("LD_PRELOAD");
            received = 0;
        }
        if (camera != 0 && waitpid(camera, NULL, WNOHANG) == camera) {
            fprintf(stderr, "CameraService exited\n");
            camera = 0;
            result = EXIT_FAILURE;
            break;
        }
        if (camera != 0 && !announced && camera_ready()) {
            if (printf("CAMERA_PID=%d\n", camera) < 0 || fflush(stdout) != 0) break;
            announced = 1;
        }
        struct pollfd inputs[] = {{STDIN_FILENO, POLLIN, 0}, {input_fd, POLLIN, 0}};
        const int ready = poll(inputs, 2, 250);
        if (ready < 0 && errno == EINTR) continue;
        if (ready < 0) {
            result = report("read camera session pipe");
            break;
        }
        if (ready == 0) continue;
        if (inputs[0].revents != 0) break;
        if (inputs[1].revents == 0) continue;
        void* buffer = size == 0 ? (char*)&header + header_bytes : frame + received;
        const size_t remaining = size == 0 ? sizeof(header) - header_bytes : size - received;
        const ssize_t length = read(input_fd, buffer, remaining);
        if (length < 0 && errno == EINTR) continue;
        if (length <= 0) {
            if (camera == 0 || video) {
                fprintf(stderr, "Camera media decoder ended\n");
                result = EXIT_FAILURE;
                break;
            }
            input_fd = -1;
            continue;
        }
        if (size == 0) {
            header_bytes += (size_t)length;
            if (header_bytes < sizeof(header)) continue;
            if (memcmp(header.magic, GUISE_LIVE_FRAME_MAGIC, 4) != 0 ||
                    header.width == 0 || header.width > 1600 || header.width % 2 != 0 ||
                    header.height == 0 || header.height > 1600 || header.height % 2 != 0) {
                fprintf(stderr, "Invalid camera frame header\n");
                result = EXIT_FAILURE;
                break;
            }
            size = (size_t)header.width * header.height * 3 / 2;
            frame = malloc(size);
            if (frame == NULL) {
                result = report("allocate camera frame");
                break;
            }
            continue;
        }
        received += (size_t)length;
        if (camera != 0 && received == size) {
            if (publish_frame(&header, frame, size) != 0) {
                result = report("publish camera frame");
                break;
            }
            received = 0;
        }
    }
    if (camera != 0) terminate_camera(camera);
    free(frame);
    return result;
}

int main(int argc, char** argv) {
    const int session = argc == 7 && strcmp(argv[1], "--session") == 0;
    const int probe = argc == 2 &&
            (strcmp(argv[1], "--check-mount") == 0 || strcmp(argv[1], "--camera") == 0);
    if (geteuid() != 0 || (!session && !probe)) return EXIT_FAILURE;
    const char* path = session ? argv[2] : "/data/local/tmp/guise-camera-load/upper/libguise_camera_diag.so";
    if (prepare_namespace(path, probe) != 0) return EXIT_FAILURE;
    if (session) {
        if (publish_target(argv[3], argv[4]) != 0) return report("configure camera target");
        return supervise(argv[6][0] != '\0', strcmp(argv[5], "VIDEO") == 0);
    }
    if (strcmp(argv[1], "--check-mount") == 0) {
        execl("/system/bin/true", "true", (char*)NULL);
        return report("exec namespace diagnostic");
    }
    return launch_camera(0);
}
