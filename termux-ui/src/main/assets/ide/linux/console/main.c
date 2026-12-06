#include <stdio.h>
#include <unistd.h>

int main(void) {
    char name[128];
    printf("Hello from Termux!\nEnter your name: ");
    fflush(stdout);
    if (!fgets(name, sizeof(name), stdin)) return 1;
    printf("Hello, %s", name);
    return 0;
}
