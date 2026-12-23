#ifndef DNSBUNKER_BRIDGE_H
#define DNSBUNKER_BRIDGE_H
#include <stdint.h>
int bridge_protect(long long token, int fd);
void bridge_closed(long long token);
#define BRIDGE_ALLOWED 0
#define BRIDGE_BLOCKED 1
#define BRIDGE_UNKNOWN 2
int bridge_check(long long token, int udp, void* app, int app_port, void* target, int target_port, int address_length);
int bridge_dns(long long token, void* data, int length, int udp, void* app, int app_port, void* server, int server_port, int address_length, void* output);
#endif
