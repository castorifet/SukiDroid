// SPDX-License-Identifier: GPL-3.0-or-later
// Debugging: what getaddrinfo(3) answers for each name given (libsystem_info's lookup through
// mDNSResponder's socket, which idroid-dns serves). Run beside a booted system.
#include <arpa/inet.h>
#include <netdb.h>
#include <stdio.h>
#include <string.h>

int main(int argc, char** argv) {
  for (int i = 1; i < argc; ++i) {
    struct addrinfo hints = {.ai_family = AF_UNSPEC, .ai_socktype = SOCK_STREAM}, *res = NULL;
    int err = getaddrinfo(argv[i], "443", &hints, &res);
    if (err) {
      printf("gai: %s: error %d (%s)\n", argv[i], err, gai_strerror(err));
      continue;
    }
    for (struct addrinfo* a = res; a; a = a->ai_next) {
      char text[64] = "?";
      if (a->ai_family == AF_INET) inet_ntop(AF_INET, &((struct sockaddr_in*)a->ai_addr)->sin_addr, text, sizeof text);
      else if (a->ai_family == AF_INET6) inet_ntop(AF_INET6, &((struct sockaddr_in6*)a->ai_addr)->sin6_addr, text, sizeof text);
      printf("gai: %s: family %d %s\n", argv[i], a->ai_family, text);
    }
    freeaddrinfo(res);
  }
  return 0;
}
