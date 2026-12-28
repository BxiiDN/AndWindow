// fork/exec for the emulator. java.lang.ProcessBuilder closes every inherited
// descriptor; QEMU needs one when the ISO comes from the system file picker.
#include <errno.h>
#include <fcntl.h>
#include <jni.h>
#include <signal.h>
#include <stdlib.h>
#include <string.h>
#include <sys/prctl.h>
#include <sys/wait.h>
#include <unistd.h>

static char **to_argv(JNIEnv *env, jobjectArray array) {
    jsize n = (*env)->GetArrayLength(env, array);
    char **out = calloc((size_t) n + 1, sizeof(char *));
    for (jsize i = 0; out && i < n; i++) {
        jstring s = (jstring) (*env)->GetObjectArrayElement(env, array, i);
        const char *utf = s ? (*env)->GetStringUTFChars(env, s, NULL) : NULL;
        out[i] = strdup(utf ? utf : "");
        if (utf) (*env)->ReleaseStringUTFChars(env, s, utf);
        (*env)->DeleteLocalRef(env, s);
    }
    return out;
}

static void free_argv(char **argv) {
    if (!argv) return;
    for (char **p = argv; *p; p++) free(*p);
    free(argv);
}

// Returns the child's pid, or -errno.
JNIEXPORT jint JNICALL
Java_io_github_bxiidn_andwindow_vm_Native_spawn(JNIEnv *env, jclass clazz, jobjectArray jargv,
                                                jobjectArray jenv, jstring jcwd, jint keep_fd, jint log_fd) {
    (void) clazz;
    char **argv = to_argv(env, jargv);
    char **envp = to_argv(env, jenv);
    const char *cwd = (*env)->GetStringUTFChars(env, jcwd, NULL);
    if (!argv || !argv[0] || !envp || !cwd) {
        free_argv(argv);
        free_argv(envp);
        if (cwd) (*env)->ReleaseStringUTFChars(env, jcwd, cwd);
        return -ENOMEM;
    }
    pid_t parent = getpid();
    pid_t pid = fork();
    if (pid == 0) {
        // Only async-signal-safe calls from here on: the parent is multithreaded.
        sigset_t none;
        sigemptyset(&none);
        sigprocmask(SIG_SETMASK, &none, NULL);  // ART threads block signals QEMU relies on
        for (int sig = 1; sig < NSIG; sig++) signal(sig, SIG_DFL);
        prctl(PR_SET_PDEATHSIG, SIGTERM);       // never outlive the app: the disk image would stay open
        if (getppid() != parent) _exit(126);
        int null = open("/dev/null", O_RDONLY);
        if (null >= 0) dup2(null, STDIN_FILENO);
        dup2(log_fd, STDOUT_FILENO);
        dup2(log_fd, STDERR_FILENO);
        for (int fd = 3; fd < 4096; fd++) {
            if (fd != keep_fd) fcntl(fd, F_SETFD, FD_CLOEXEC);
        }
        if (keep_fd >= 3) fcntl(keep_fd, F_SETFD, 0);
        if (chdir(cwd) != 0) _exit(125);
        execve(argv[0], argv, envp);
        _exit(127);
    }
    int err = errno;
    free_argv(argv);
    free_argv(envp);
    (*env)->ReleaseStringUTFChars(env, jcwd, cwd);
    return pid > 0 ? pid : -err;
}

// Blocks until the child ends. Exit code, or 128 + signal number.
JNIEXPORT jint JNICALL
Java_io_github_bxiidn_andwindow_vm_Native_waitFor(JNIEnv *env, jclass clazz, jint pid) {
    (void) env;
    (void) clazz;
    int status = 0;
    while (waitpid(pid, &status, 0) < 0) {
        if (errno != EINTR) return -errno;
    }
    return WIFEXITED(status) ? WEXITSTATUS(status) : 128 + WTERMSIG(status);
}

JNIEXPORT void JNICALL
Java_io_github_bxiidn_andwindow_vm_Native_signal(JNIEnv *env, jclass clazz, jint pid, jint sig) {
    (void) env;
    (void) clazz;
    if (pid > 0) kill(pid, sig);
}
