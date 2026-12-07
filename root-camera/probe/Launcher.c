#define _GNU_SOURCE
#include "LiveFrames.h"

#include <dlfcn.h>
#include <errno.h>
#include <fcntl.h>
#include <grp.h>
#include <linux/capability.h>
#include <poll.h>
#include <sched.h>
#include <signal.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <sys/mman.h>
#include <sys/mount.h>
#include <sys/prctl.h>
#include <sys/resource.h>
#include <sys/stat.h>
#include <sys/syscall.h>
#include <sys/wait.h>
#include <sys/xattr.h>
#include <time.h>
#include <unistd.h>

static const char library_label[] = "u:object_r:system_lib_file:s0";
static const char vendor_label[] = "u:object_r:vendor_file:s0";
static const char vendor_dir[] = "/vendor/lib64/hw/mt6983";
static const char vendor_library[] = "/vendor/lib64/hw/mt6983/libguise_camera_isp.so";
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
    if (mount("tmpfs", directory, "tmpfs", MS_NOSUID | MS_NODEV, "size=384m,mode=0755") != 0) {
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

static int prepare_vendor(const char* source) {
    if (mount("tmpfs", vendor_dir, "tmpfs", MS_NOSUID | MS_NODEV, "size=1m,mode=0755") != 0 ||
            setxattr(vendor_dir, "security.selinux", vendor_label, sizeof(vendor_label), 0) != 0 ||
            mount_file(source, vendor_library) != 0) return report("mount private ISP extension");
    return EXIT_SUCCESS;
}

static int attach_supervisor(pid_t supervisor) {
    return supervisor != 0 &&
            (prctl(PR_SET_PDEATHSIG, SIGTERM) != 0 || getppid() != supervisor);
}

static int set_context(const char* context) {
    void* selinux = dlopen("libselinux.so", RTLD_NOW);
    int (*set_exec_context)(const char*) = selinux ? dlsym(selinux, "setexeccon") : NULL;
    return set_exec_context == NULL || set_exec_context(context) != 0;
}

static int launch_camera(pid_t supervisor) {
    if (set_context("u:r:cameraserver:s0") != 0) return report("set camera service context");

    const gid_t groups[] = {1004, 1006, 1026, 3009};
    const struct rlimit realtime = {10, 10};
    if (setrlimit(RLIMIT_RTPRIO, &realtime) != 0 ||
            setgroups(sizeof(groups) / sizeof(groups[0]), groups) != 0 ||
            setgid(1005) != 0 || setuid(1047) != 0) {
        return report("set camera service credentials");
    }
    if (attach_supervisor(supervisor)) {
        return report("attach camera service to supervisor");
    }
    execl("/system/bin/cameraserver", "cameraserver", (char*)NULL);
    return report("exec diagnostic camera service");
}

static int launch_vendor(pid_t supervisor) {
    const gid_t groups[] = {1000, 1003, 1004, 1006, 1013, 1015, 1026};
    if (setenv("LD_PRELOAD", vendor_library, 1) != 0 ||
            set_context("u:r:mtk_hal_camera:s0") != 0 ||
            prctl(PR_SET_KEEPCAPS, 1, 0, 0, 0) != 0 ||
            setgroups(sizeof(groups) / sizeof(groups[0]), groups) != 0 ||
            setgid(1005) != 0 || setuid(1047) != 0 || attach_supervisor(supervisor)) {
        return report("set vendor camera credentials");
    }
    struct __user_cap_header_struct header = {_LINUX_CAPABILITY_VERSION_3, 0};
    const unsigned mask = 1U << CAP_SYS_NICE;
    struct __user_cap_data_struct caps[2] = {{mask, mask, mask}, {0, 0, 0}};
    struct sched_param priority = {.sched_priority = 4};
    if (syscall(SYS_capset, &header, caps) != 0 ||
            prctl(PR_CAP_AMBIENT, PR_CAP_AMBIENT_RAISE, CAP_SYS_NICE, 0, 0) != 0 ||
            sched_setscheduler(0, SCHED_RR, &priority) != 0) {
        return report("set vendor camera scheduling");
    }
    execl("/vendor/bin/hw/camerahalserver", "camerahalserver", (char*)NULL);
    return report("exec vendor camera");
}

static void stop_session(int signal_number) {
    (void)signal_number;
    stop_requested = 1;
}

static struct GuiseFrameRing* create_ring(size_t bytes) {
    const int fd = open(GUISE_FRAME_RING_PATH, O_RDWR | O_CREAT | O_EXCL | O_CLOEXEC, 0444);
    if (fd < 0) return MAP_FAILED;
    void* mapping = MAP_FAILED;
    if (fchmod(fd, 0444) == 0 &&
            fsetxattr(fd, "security.selinux", library_label, sizeof(library_label), 0) == 0 &&
            ftruncate(fd, bytes) == 0) {
        mapping = mmap(NULL, bytes, PROT_READ | PROT_WRITE, MAP_SHARED, fd, 0);
    }
    const int error = errno;
    close(fd);
    errno = error;
    return mapping;
}

static int publish_frame(const struct GuiseLiveFrameHeader* header, const void* data, size_t size,
                         struct GuiseFrameRing* ring, uint64_t* position, size_t data_bytes) {
    struct timespec now;
    if (clock_gettime(CLOCK_BOOTTIME, &now) != 0) return -1;
    const int64_t time = (int64_t)now.tv_sec * 1000000000LL + now.tv_nsec;
    uint64_t offset = *position % data_bytes;
    if (size > data_bytes - offset) {
        *position += data_bytes - offset;
        offset = 0;
    }
    const uint64_t next = __atomic_load_n(&ring->next, __ATOMIC_RELAXED);
    uint64_t first = __atomic_load_n(&ring->first, __ATOMIC_RELAXED);
    while (first < next) {
        const struct GuiseFrameEntry* previous = &ring->entries[first % GUISE_FRAME_HISTORY_SLOTS];
        if (next - first < GUISE_FRAME_HISTORY_SLOTS &&
                *position + size - previous->position <= data_bytes &&
                time - previous->published_ns <= GUISE_FRAME_HISTORY_NS) break;
        ++first;
    }
    __atomic_store_n(&ring->first, first, __ATOMIC_RELEASE);
    // Readers validate the index after copying. Invalidate recycled data before writing it.
    __atomic_thread_fence(__ATOMIC_SEQ_CST);
    memcpy((char*)(ring + 1) + offset, data, size);
    if (clock_gettime(CLOCK_BOOTTIME, &now) != 0) return -1;
    struct GuiseFrameEntry* entry = &ring->entries[next % GUISE_FRAME_HISTORY_SLOTS];
    __atomic_store_n(&entry->position, *position, __ATOMIC_RELAXED);
    __atomic_store_n(&entry->width, header->width, __ATOMIC_RELAXED);
    __atomic_store_n(&entry->height, header->height, __ATOMIC_RELAXED);
    __atomic_store_n(&entry->published_ns, (int64_t)now.tv_sec * 1000000000LL + now.tv_nsec, __ATOMIC_RELAXED);
    *position += size;
    __atomic_store_n(&ring->next, next + 1, __ATOMIC_RELEASE);
    return 0;
}

static int publish_target(const char* package, const char* uid, int media, const char* geometry) {
    const int fd = open(GUISE_TARGET_PATH, O_WRONLY | O_CREAT | O_EXCL | O_CLOEXEC, 0444);
    if (fd < 0) return -1;
    const int status = dprintf(fd, "%s %s %d %s\n", package, uid, media, geometry) < 0 ||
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

static int camera_ready(const char* expected) {
    FILE* status = popen("/system/bin/dumpsys -t 1 media.camera", "r");
    if (status == NULL) return 0;
    char line[128];
    int ready = 0;
    while (fgets(line, sizeof(line), status) != NULL) {
        if (strcmp(line, expected) == 0) ready = 1;
    }
    pclose(status);
    return ready;
}

static pid_t start_service(int (*launch)(pid_t)) {
    const pid_t parent = getpid();
    const pid_t child = fork();
    if (child != 0) return child;
    signal(SIGTERM, SIG_DFL);
    signal(SIGINT, SIG_DFL);
    signal(SIGHUP, SIG_DFL);
    signal(SIGPIPE, SIG_DFL);
    close(STDIN_FILENO);
    close(3);
    _exit(launch(parent));
}

static int supervise(int media, int video, int with_vendor, const char* expected_cameras) {
    struct GuiseLiveFrameHeader header = {};
    size_t header_bytes = 0;
    size_t size = 0;
    size_t capacity = 0;
    char* frame = NULL;
    int input_fd = media ? 3 : -1;
    struct sigaction action = {.sa_handler = stop_session};
    sigemptyset(&action.sa_mask);
    sigaction(SIGTERM, &action, NULL);
    sigaction(SIGINT, &action, NULL);
    sigaction(SIGHUP, &action, NULL);
    signal(SIGPIPE, SIG_IGN);

    pid_t camera = 0;
    pid_t vendor = 0;
    const size_t data_bytes = video ? GUISE_FRAME_HISTORY_BYTES :
                              GUISE_MAX_FRAME_SIDE * GUISE_MAX_FRAME_SIDE * 3 / 2;
    const size_t ring_bytes = sizeof(struct GuiseFrameRing) + data_bytes;
    struct GuiseFrameRing* ring = media ? create_ring(ring_bytes) : NULL;
    if (ring == MAP_FAILED) return report("create shared camera frame ring");
    uint64_t position = 0;
    int announced = 0;
    size_t received = 0;
    int result = EXIT_SUCCESS;
    while (!stop_requested) {
        if (camera == 0 && (!media || (size != 0 && received == size))) {
            if (size != 0 && publish_frame(&header, frame, size, ring, &position, data_bytes) != 0) {
                result = report("publish initial camera frame");
                break;
            }
            if (with_vendor && (vendor = start_service(launch_vendor)) <= 0) {
                result = report("fork vendor camera service");
                break;
            }
            camera = start_service(launch_camera);
            if (camera <= 0) {
                result = report("fork camera service");
                break;
            }
            unsetenv("LD_PRELOAD");
            header_bytes = 0;
            size = 0;
            received = 0;
        }
        if (vendor > 0 && waitpid(vendor, NULL, WNOHANG) == vendor) {
            fprintf(stderr, "Vendor camera exited\n");
            vendor = 0;
            result = EXIT_FAILURE;
            break;
        }
        if (camera != 0 && waitpid(camera, NULL, WNOHANG) == camera) {
            fprintf(stderr, "CameraService exited\n");
            camera = 0;
            result = EXIT_FAILURE;
            break;
        }
        if (camera != 0 && !announced && camera_ready(expected_cameras)) {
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
                    header.width == 0 || header.width > GUISE_MAX_FRAME_SIDE || header.width % 2 != 0 ||
                    header.height == 0 || header.height > GUISE_MAX_FRAME_SIDE || header.height % 2 != 0) {
                fprintf(stderr, "Invalid camera frame header\n");
                result = EXIT_FAILURE;
                break;
            }
            size = (size_t)header.width * header.height * 3 / 2;
            if (size > capacity) {
                char* resized = realloc(frame, size);
                if (resized == NULL) {
                    result = report("allocate camera frame");
                    break;
                }
                frame = resized;
                capacity = size;
            }
            continue;
        }
        received += (size_t)length;
        if (camera > 0 && received == size) {
            if (publish_frame(&header, frame, size, ring, &position, data_bytes) != 0) {
                result = report("publish camera frame");
                break;
            }
            header_bytes = 0;
            size = 0;
            received = 0;
        }
    }
    if (camera > 0) terminate_camera(camera);
    if (vendor > 0) terminate_camera(vendor);
    free(frame);
    if (ring != NULL) munmap(ring, ring_bytes);
    return result;
}

int main(int argc, char** argv) {
    const int session = argc == 10 && strcmp(argv[1], "--session") == 0;
    const int probe = argc == 2 &&
            (strcmp(argv[1], "--check-mount") == 0 || strcmp(argv[1], "--camera") == 0);
    if (geteuid() != 0 || (!session && !probe)) return EXIT_FAILURE;
    const char* path = session ? argv[2] : "/data/local/tmp/guise-camera-load/upper/libguise_camera_diag.so";
    if (prepare_namespace(path, probe) != 0) return EXIT_FAILURE;
    if (session) {
        const int media = argv[6][0] != '\0';
        const int video = media && strcmp(argv[5], "VIDEO") == 0;
        const int vendor = argv[7][0] != '\0';
        if (vendor && prepare_vendor(argv[7]) != 0) return EXIT_FAILURE;
        if (publish_target(argv[3], argv[4], video ? 2 : media, argv[8]) != 0) {
            return report("configure camera target");
        }
        char expected_cameras[64];
        const int length = snprintf(expected_cameras, sizeof(expected_cameras),
                                    "Number of camera devices: %s\n", argv[9]);
        if (length < 0 || (size_t)length >= sizeof(expected_cameras)) return EXIT_FAILURE;
        return supervise(media, video, vendor, expected_cameras);
    }
    if (strcmp(argv[1], "--check-mount") == 0) {
        execl("/system/bin/true", "true", (char*)NULL);
        return report("exec namespace diagnostic");
    }
    return launch_camera(0);
}
