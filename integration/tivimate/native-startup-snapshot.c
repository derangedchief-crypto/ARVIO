/*
 * Read-only x86_64 emulator diagnostic for the pinned host library.
 * Temporarily stops each thread, reads frame state, then detaches.
 * Does not change registers, memory, validation checks, or APK contents.
 */
#include <dirent.h>
#include <elf.h>
#include <errno.h>
#include <fcntl.h>
#include <inttypes.h>
#include <stdint.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <sys/ptrace.h>
#include <sys/uio.h>
#include <sys/wait.h>
#include <unistd.h>

static int memory;
static int read_value(uint64_t address, uint64_t *out) {
    return pread(memory, out, sizeof(*out), (off_t)address) == (ssize_t)sizeof(*out);
}

static void snapshot(uint64_t frame) {
    static const struct { const char *name; int offset; } slots[] = {
        {"apk_path", -0x25e0}, {"archive_buffer", -0x25e8},
        {"archive_length", -0x2038}, {"decoded_buffer", -0x25f8},
        {"decoded_length", -0x2040}, {"result", -0x3c50},
        {"retry_counter", -0x3c54}
    };
    puts("Located pinned JNI_OnLoad suspended frame");
    for (size_t i = 0; i < sizeof(slots)/sizeof(slots[0]); i++) {
        uint64_t value = 0;
        if (!read_value(frame + slots[i].offset, &value)) continue;
        printf("%s=0x%" PRIx64 "\n", slots[i].name, value);
        if (strcmp(slots[i].name, "apk_path") == 0 && value) {
            char path[512] = {0};
            ssize_t n = pread(memory, path, sizeof(path)-1, (off_t)value);
            if (n > 0 && path[0] == '/' && memchr(path, 0, (size_t)n))
                printf("apk_path_text=%s\n", path);
        }
    }
}

int main(int argc, char **argv) {
    if (argc != 2) return 2;
    int pid = atoi(argv[1]);
    if (pid <= 0) return 2;
    char path[128], line[1024];
    snprintf(path, sizeof(path), "/proc/%d/maps", pid);
    FILE *maps = fopen(path, "r");
    if (!maps) { perror("maps"); return 1; }
    uint64_t base = 0;
    while (fgets(line, sizeof(line), maps)) {
        unsigned long long start, end, offset;
        char flags[8];
        if (strstr(line, "/libavutil.so") &&
            sscanf(line, "%llx-%llx %7s %llx", &start, &end, flags, &offset) == 4 &&
            offset == 0) base = start;
    }
    fclose(maps);
    if (!base) { puts("No pinned libavutil mapping"); return 1; }
    snprintf(path, sizeof(path), "/proc/%d/mem", pid);
    memory = open(path, O_RDONLY | O_CLOEXEC);
    if (memory < 0) { perror("memory"); return 1; }
    snprintf(path, sizeof(path), "/proc/%d/task", pid);
    DIR *tasks = opendir(path);
    if (!tasks) { perror("tasks"); close(memory); return 1; }
    struct dirent *entry;
    int found = 0;
    while ((entry = readdir(tasks))) {
        int tid = atoi(entry->d_name);
        if (tid <= 0) continue;
        if (ptrace(PTRACE_ATTACH, tid, 0, 0) != 0) {
            fprintf(stderr, "attach %d: %s\n", tid, strerror(errno));
            continue;
        }
        int status;
        pid_t stopped;
        do { stopped = waitpid(tid, &status, __WALL); } while (stopped < 0 && errno == EINTR);
        uint64_t regs[27] = {0};
        struct iovec io = {regs, sizeof(regs)};
        if (stopped == tid && WIFSTOPPED(status) &&
            ptrace(PTRACE_GETREGSET, tid, (void *)NT_PRSTATUS, &io) == 0) {
            uint64_t frame = regs[4]; /* Linux x86_64 rbp */
            int matched = 0;
            for (int depth = 0; depth < 32 && frame; depth++) {
                uint64_t parent, ret;
                if (!read_value(frame, &parent) || !read_value(frame + 8, &ret)) break;
                /* Unwinder reports return-PC minus one (0x46f76).
                 * The actual saved return address is 0x46f77. */
                if (ret == base + 0x46f77) {
                    printf("tid=%d\n", tid);
                    snapshot(parent);
                    found++;
                    matched = 1;
                    break;
                }
                if (parent <= frame || parent - frame > 1024 * 1024) break;
                frame = parent;
            }
            /* Bionic's poll wrappers may omit frame pointers. In that case
             * rbp still belongs to JNI_OnLoad and its return address is on rsp.
             * Confirm the retry counter before interpreting that candidate. */
            for (int word = 0; !matched && word < 256; word++) {
                uint64_t ret, counter;
                if (!read_value(regs[19] + word * 8, &ret)) break;
                if (ret != base + 0x46f77) continue;
                printf("tid=%d frameless-poll return found; rbp=0x%" PRIx64 "\n", tid, regs[4]);
                if (read_value(regs[4] - 0x3c54, &counter) && (uint32_t)counter == 5) {
                    snapshot(regs[4]);
                    found++;
                    matched = 1;
                } else {
                    puts("Candidate frame not validated; no state interpreted");
                }
            }
        }
        if (ptrace(PTRACE_DETACH, tid, 0, 0) != 0)
            fprintf(stderr, "detach %d: %s\n", tid, strerror(errno));
    }
    closedir(tasks);
    close(memory);
    printf("JNI wait frames found: %d\n", found);
    return 0;
}
