// Origami Terminal's pseudo-terminals (decision #148): a shell that believes it has a real terminal,
// so interactive programs (vim, top, ssh, password prompts, Ctrl-C) work. Java can't open a pty or
// make one a process's controlling terminal, hence these few calls.
#include <jni.h>
#include <errno.h>
#include <fcntl.h>
#include <signal.h>
#include <stdlib.h>
#include <string.h>
#include <sys/ioctl.h>
#include <sys/wait.h>
#include <termios.h>
#include <unistd.h>

static void fail(JNIEnv *env, const char *what) {
    char msg[256];
    snprintf(msg, sizeof msg, "%s: %s", what, strerror(errno));
    (*env)->ThrowNew(env, (*env)->FindClass(env, "java/io/IOException"), msg);
}

static char **strings(JNIEnv *env, jobjectArray arr) {
    jsize n = arr ? (*env)->GetArrayLength(env, arr) : 0;
    char **out = calloc(n + 1, sizeof(char *));
    for (jsize i = 0; i < n; i++) {
        jstring s = (jstring) (*env)->GetObjectArrayElement(env, arr, i);
        const char *c = (*env)->GetStringUTFChars(env, s, NULL);
        out[i] = strdup(c);
        (*env)->ReleaseStringUTFChars(env, s, c);
        (*env)->DeleteLocalRef(env, s);
    }
    return out;
}

/** Starts argv[0] with env on a new pty of rows x cols, in cwd. Returns {master fd, pid}. */
JNIEXPORT jintArray JNICALL
Java_com_hejitech_kiln_terminal_Pty_start(JNIEnv *env, jclass cls, jobjectArray jargv, jobjectArray jenv,
                                          jstring jcwd, jint rows, jint cols) {
    int master = posix_openpt(O_RDWR | O_NOCTTY | O_CLOEXEC);
    if (master < 0) { fail(env, "posix_openpt"); return NULL; }
    if (grantpt(master) || unlockpt(master)) { fail(env, "grantpt"); close(master); return NULL; }
    char slave_name[64];
    if (ptsname_r(master, slave_name, sizeof slave_name)) { fail(env, "ptsname"); close(master); return NULL; }

    // UTF-8 input, so backspace erases a whole character.
    struct termios tio;
    if (tcgetattr(master, &tio) == 0) { tio.c_iflag |= IUTF8; tio.c_iflag &= ~(IXON | IXOFF); tcsetattr(master, TCSANOW, &tio); }
    struct winsize ws = { .ws_row = rows, .ws_col = cols };
    ioctl(master, TIOCSWINSZ, &ws);

    char **argv = strings(env, jargv), **envp = strings(env, jenv);
    const char *c = (*env)->GetStringUTFChars(env, jcwd, NULL);
    char *cwd = strdup(c);
    (*env)->ReleaseStringUTFChars(env, jcwd, c);

    pid_t pid = fork();
    if (pid < 0) { fail(env, "fork"); close(master); return NULL; }
    if (pid == 0) {
        // The child: its own session, with the pty as its controlling terminal and stdio.
        sigset_t none; sigemptyset(&none); sigprocmask(SIG_SETMASK, &none, NULL);
        for (int s = 1; s < 32; s++) signal(s, SIG_DFL);
        setsid();
        int slave = open(slave_name, O_RDWR);
        if (slave < 0) _exit(126);
        ioctl(slave, TIOCSCTTY, 0);
        dup2(slave, 0); dup2(slave, 1); dup2(slave, 2);
        // Nothing of this app's (binder, the pty master) leaks into the shell.
        for (int fd = 3; fd < 1024; fd++) close(fd);
        if (chdir(cwd) != 0) { /* stay where we are */ }
        execve(argv[0], argv, envp);
        _exit(127);
    }
    for (char **p = argv; *p; p++) free(*p);
    for (char **p = envp; *p; p++) free(*p);
    free(argv); free(envp); free(cwd);

    jintArray out = (*env)->NewIntArray(env, 2);
    jint vals[2] = { master, pid };
    (*env)->SetIntArrayRegion(env, out, 0, 2, vals);
    return out;
}

JNIEXPORT void JNICALL
Java_com_hejitech_kiln_terminal_Pty_resize(JNIEnv *env, jclass cls, jint fd, jint rows, jint cols) {
    struct winsize ws = { .ws_row = rows, .ws_col = cols };
    ioctl(fd, TIOCSWINSZ, &ws);   // the kernel sends the foreground job SIGWINCH
}

/** Waits for pid to end; its exit code, or 128 + the signal that ended it. */
JNIEXPORT jint JNICALL
Java_com_hejitech_kiln_terminal_Pty_waitFor(JNIEnv *env, jclass cls, jint pid) {
    int status;
    while (waitpid(pid, &status, 0) < 0) if (errno != EINTR) return -1;
    if (WIFEXITED(status)) return WEXITSTATUS(status);
    if (WIFSIGNALED(status)) return 128 + WTERMSIG(status);
    return -1;
}

/** Hangs up on the session, as closing a terminal window does. */
JNIEXPORT void JNICALL
Java_com_hejitech_kiln_terminal_Pty_hangUp(JNIEnv *env, jclass cls, jint pid) {
    kill(-pid, SIGHUP);
    kill(pid, SIGHUP);
}
