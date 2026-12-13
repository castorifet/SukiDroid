// SPDX-License-Identifier: GPL-3.0-or-later
// Debugging: shells on a pseudo-terminal as MTerminal, NewTerm and Filza's terminal run them
// (forkpty, then commands typed at the master), with what the terminal shows, escaped. Runs
// as a launchd job once the Home Screen is up; writes /private/var/mobile/ptytest.txt.
#include <dirent.h>
#include <errno.h>
#include <locale.h>
#include <fcntl.h>
#include <poll.h>
#include <signal.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <sys/ioctl.h>
#include <sys/wait.h>
#include <termios.h>
#include <time.h>
#include <unistd.h>
#include <util.h>

static FILE* out;

static void show(const char* what, const char* buf, ssize_t n) {
  fprintf(out, "  %s (%zd): \"", what, n);
  for (ssize_t i = 0; i < n; ++i) {
    unsigned char c = (unsigned char)buf[i];
    if (c == '\n') fputs("\\n", out);
    else if (c == '\r') fputs("\\r", out);
    else if (c == 27) fputs("\\e", out);
    else if (c < 32 || c >= 127) fprintf(out, "\\x%02x", c);
    else fputc(c, out);
  }
  fputs("\"\n", out);
  fflush(out);
}

// What the master gives within ms, after the last byte.
static void drain(int master, int ms, const char* what) {
  char buf[8192];
  ssize_t total = 0;
  for (;;) {
    struct pollfd p = {master, POLLIN, 0};
    int r = poll(&p, 1, ms);
    if (r <= 0) break;
    if (p.revents & (POLLHUP | POLLERR) && !(p.revents & POLLIN)) {
      fprintf(out, "  %s: hangup (revents %#x)\n", what, p.revents);
      break;
    }
    ssize_t n = read(master, buf + total, sizeof buf - 1 - (size_t)total);
    if (n <= 0) {
      fprintf(out, "  %s: read %zd errno %d\n", what, n, errno);
      break;
    }
    total += n;
    if (total >= (ssize_t)sizeof buf - 1) break;
  }
  show(what, buf, total);
}

static void state(pid_t pid, const char* when) {
  int st = 0;
  pid_t r = waitpid(pid, &st, WNOHANG | WUNTRACED);
  if (r == 0) fprintf(out, "  [%s] child running\n", when);
  else if (r < 0) fprintf(out, "  [%s] waitpid errno %d\n", when, errno);
  else if (WIFSTOPPED(st)) fprintf(out, "  [%s] child STOPPED by signal %d\n", when, WSTOPSIG(st));
  else if (WIFEXITED(st)) fprintf(out, "  [%s] child exited %d\n", when, WEXITSTATUS(st));
  else if (WIFSIGNALED(st)) fprintf(out, "  [%s] child killed by signal %d\n", when, WTERMSIG(st));
  fflush(out);
}

static void run(const char* label, char* const argv[]) {
  fprintf(out, "== %s:", label);
  for (int i = 0; argv[i]; ++i) fprintf(out, " %s", argv[i]);
  fprintf(out, "\n");
  if (access(argv[0], X_OK) != 0) {
    fprintf(out, "  no %s (errno %d)\n", argv[0], errno);
    return;
  }
  int master = -1;
  struct winsize ws = {40, 100, 0, 0};
  pid_t pid = forkpty(&master, NULL, NULL, &ws);
  if (pid < 0) {
    fprintf(out, "  forkpty: errno %d %s\n", errno, strerror(errno));
    fflush(out);
    return;
  }
  if (pid == 0) {
    setenv("TERM", "xterm-256color", 1);
    setenv("HOME", "/var/mobile", 1);
    setenv("PATH", "/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin", 1);
    if (!strstr(label, "C locale")) setenv("LANG", "en_US.UTF-8", 1);
    else unsetenv("LANG");
    execv(argv[0], argv);
    _exit(127);
  }
  fprintf(out, "  pid %d master fd %d tty %s\n", pid, master, ptsname(master) ?: "?");
  drain(master, strcmp(label, "login") ? 3000 : 15000, "prompt");
  state(pid, "after prompt");
  const char* commands[] = {"echo one-$((1+1))\r", "echo two-$((2+2))\r", "id; pwd\r", "ls /var/mobile | head -3\r",
                            "echo three\r"};
  for (size_t i = 0; i < sizeof commands / sizeof *commands; ++i) {
    char what[64];
    snprintf(what, sizeof what, "after command %zu", i + 1);
    if (write(master, commands[i], strlen(commands[i])) < 0) fprintf(out, "  write errno %d\n", errno);
    drain(master, 3000, what);
    state(pid, what);
  }
  // ^C while a command runs: it ends the command, not the shell, which prompts again.
  if (write(master, "sleep 30\r", 9) < 0) fprintf(out, "  write errno %d\n", errno);
  drain(master, 1500, "sleep 30");
  if (write(master, "\x03", 1) < 0) fprintf(out, "  write errno %d\n", errno);
  drain(master, 3000, "after ^C");
  state(pid, "after ^C");
  if (write(master, "echo after-int\r", 15) < 0) fprintf(out, "  write errno %d\n", errno);
  drain(master, 3000, "after ^C, a command");
  state(pid, "after ^C, a command");
  if (write(master, "exit\r", 5) < 0) fprintf(out, "  write errno %d\n", errno);
  drain(master, 2000, "after exit");
  state(pid, "after exit");
  kill(pid, SIGKILL);
  waitpid(pid, NULL, 0);
  close(master);
}

// Which locales libc can set: readline (bash) takes setlocale(LC_CTYPE, $LANG) as a string.
static void locales(void) {
  const char* names[] = {"en_US.UTF-8", "UTF-8", "C.UTF-8", "en_US", ""};
  for (size_t i = 0; i < sizeof names / sizeof *names; ++i) {
    errno = 0;
    const char* r = setlocale(LC_CTYPE, names[i]);
    fprintf(out, "locale: setlocale(LC_CTYPE, \"%s\") = %s%s%s (errno %d)\n", names[i], r ? "\"" : "",
            r ? r : "NULL", r ? "\"" : "", errno);
    setlocale(LC_CTYPE, "C");
  }
  const char* files[] = {"/usr/share/locale/en_US.UTF-8/LC_CTYPE", "/usr/share/locale/UTF-8/LC_CTYPE",
                         "/usr/share/locale/en_US.UTF-8", "/usr/share/locale"};
  for (size_t i = 0; i < sizeof files / sizeof *files; ++i)
    fprintf(out, "locale: %s: %s\n", files[i], access(files[i], F_OK) == 0 ? "present" : strerror(errno));
  DIR* d = opendir("/usr/share/locale");
  int n = 0, utf = 0;
  if (d) {
    struct dirent* e;
    fprintf(out, "locale: /usr/share/locale has:");
    while ((e = readdir(d))) {
      ++n;
      if (strstr(e->d_name, "UTF") || strstr(e->d_name, "en_US")) fprintf(out, " %s", e->d_name), ++utf;
    }
    closedir(d);
    fprintf(out, " (%d entries, %d shown)\n", n, utf);
  }
  fflush(out);
}

int main(void) {
  const char* path = getenv("PTYTEST_OUT") ?: "/private/var/mobile/ptytest.txt";
  out = fopen(path, "a") ?: stdout;
  fprintf(out, "ptytest: uid %d, waiting for the Home Screen\n", getuid());
  fflush(out);
  for (int i = 0; i < 900 && access("/private/var/idroid/home-ready", F_OK) != 0; ++i) sleep(1);
  sleep(25);
  locales();
  run("dash", (char*[]){"/bin/sh", "-i", NULL});
  run("bash", (char*[]){"/bin/bash", "-i", NULL});
  run("bash, C locale", (char*[]){"/bin/bash", "-i", NULL});
  run("zsh", (char*[]){"/bin/zsh", "-i", NULL});
  run("login", (char*[]){"/usr/bin/login", "-fp", "mobile", NULL});
  fprintf(out, "ptytest: done\n");
  return 0;
}
