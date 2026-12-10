#ifndef ALGORITHM_TYPES_H
#define ALGORITHM_TYPES_H
#include <stdbool.h>
#include <stdlib.h>
#include <string.h>
#include <limits.h>
#include <stdint.h>
#include <stdio.h>
typedef struct ListNode { int val; struct ListNode *next; } ListNode;
typedef struct TreeNode { int val; struct TreeNode *left, *right; } TreeNode;
typedef struct Node { int val; struct Node *next, *random; } Node;
#endif
