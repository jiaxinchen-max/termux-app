#include "practice.h"
#include <stdio.h>
#include <string.h>
#include <unistd.h>

int main(int argc, char **argv) {
    if (argc == 2 && strcmp(argv[1], "--case") == 0) {
        size_t size=0, capacity=4096; char* buffer=malloc(capacity); if(!buffer) return 2;
        int ch; while((ch=getchar())!=EOF) {if(size+1>=capacity) {capacity*=2; if(capacity>16777216) {free(buffer);return 2;} char* grown=realloc(buffer,capacity);if(!grown) {free(buffer);return 2;}buffer=grown;}buffer[size++]=(char)ch;}buffer[size]=0;
        cJSON *input = cJSON_Parse(buffer); free(buffer);
        if (!cJSON_IsArray(input)) { cJSON_Delete(input); return 2; }
        puts("@ALGORITHM_READY@"); fflush(stdout);
        cJSON *answer = run_case(input);
        if (!answer) { fputs("包装器没有返回结果。\n", stderr); cJSON_Delete(input); return 1; }
        char *text = cJSON_PrintUnformatted(answer);
        if (!text) { cJSON_Delete(answer); cJSON_Delete(input); return 2; }
        printf("\n@ALGORITHM_RESULT@%s\n", text);
        free(text);
        cJSON_Delete(answer);
        cJSON_Delete(input);
        return 0;
    }
    execlp("python3", "python3", "practice/judge.py", argv[0], (char *)NULL);
    perror("需要 Python 3，请在偏好设置中准备工具链");
    return 2;
}
