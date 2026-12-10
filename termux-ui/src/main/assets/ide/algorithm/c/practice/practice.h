#ifndef ALGORITHM_PRACTICE_H
#define ALGORITHM_PRACTICE_H
#include "cJSON.h"
#include <stdlib.h>

#include "types.h"
static inline cJSON *output_int(int value) { return cJSON_CreateNumber(value); }
static inline cJSON *output_bool(int value) { return cJSON_CreateBool(value); }
static inline cJSON *output_ints(const int *values, int count) {
    return cJSON_CreateIntArray(values, count);
}
static inline int *input_ints(const cJSON *array, int *count) {
    *count = cJSON_GetArraySize(array);
    int *values = calloc((size_t)(*count ? *count : 1), sizeof(int));
    if (!values) abort();
    int index = 0;
    const cJSON *item;
    cJSON_ArrayForEach(item, array) values[index++] = (int)cJSON_GetNumberValue(item);
    return values;
}
static inline ListNode *input_list(const cJSON *array) {
    ListNode head = {0, NULL}, *tail = &head;
    const cJSON *value;
    cJSON_ArrayForEach(value, array) {
        tail->next = calloc(1, sizeof(ListNode));
        if (!tail->next) abort();
        tail = tail->next;
        tail->val = (int)cJSON_GetNumberValue(value);
    }
    return head.next;
}
static inline cJSON *output_list(const ListNode *head) {
    cJSON *result = cJSON_CreateArray();
    for (int count = 0; head; head = head->next) {
        if (++count > 100000) { cJSON_Delete(result); return NULL; }
        cJSON_AddItemToArray(result, output_int(head->val));
    }
    return result;
}

static inline TreeNode *input_tree(const cJSON *values) {
    int size = cJSON_GetArraySize(values);
    if (!size || cJSON_IsNull(cJSON_GetArrayItem(values, 0))) return NULL;
    TreeNode *root = calloc(1, sizeof(TreeNode));
    TreeNode **queue = calloc((size_t)size, sizeof(TreeNode *));
    if (!root || !queue) abort();
    root->val = (int)cJSON_GetNumberValue(cJSON_GetArrayItem(values, 0));
    queue[0] = root;
    int begin = 0, end = 1;
    const cJSON *cursor = values->child->next;
    while (begin < end && cursor) {
        TreeNode *node = queue[begin++];
        TreeNode **children[2] = {&node->left, &node->right};
        for (int side = 0; side < 2 && cursor; side++) {
            const cJSON *value = cursor;
            cursor = cursor->next;
            if (!cJSON_IsNull(value)) {
                TreeNode *child = calloc(1, sizeof(TreeNode));
                if (!child) abort();
                child->val = (int)cJSON_GetNumberValue(value);
                *children[side] = child;
                queue[end++] = child;
            }
        }
    }
    free(queue);
    return root;
}
static inline cJSON *output_tree(const TreeNode *root) {
    cJSON *result = cJSON_CreateArray();
    if (!root) return result;
    size_t begin = 0, end = 1, capacity = 32;
    const TreeNode **queue = malloc(capacity * sizeof(TreeNode *));
    if (!queue) abort();
    queue[0] = root;
    while (begin < end) {
        const TreeNode *node = queue[begin++];
        if (!node) { cJSON_AddItemToArray(result, cJSON_CreateNull()); continue; }
        if (end + 2 > 200001) { free(queue); cJSON_Delete(result); return NULL; }
        cJSON_AddItemToArray(result, output_int(node->val));
        if (end + 2 > capacity) {
            capacity *= 2;
            const TreeNode **grown = realloc(queue, capacity * sizeof(TreeNode *));
            if (!grown) abort();
            queue = grown;
        }
        queue[end++] = node->left;
        queue[end++] = node->right;
    }
    free(queue);
    int size = cJSON_GetArraySize(result);
    while (size && cJSON_IsNull(cJSON_GetArrayItem(result, size - 1)))
        cJSON_DeleteItemFromArray(result, --size);
    return result;
}

cJSON *run_case(const cJSON *input);

static inline char** input_strings(const cJSON* values,int* size) {
    *size=cJSON_GetArraySize(values); char** out=calloc((size_t)(*size+1),sizeof(char*)); if(!out) abort();
    for(int i=0;i<*size;i++) out[i]=cJSON_GetStringValue(cJSON_GetArrayItem(values,i)); return out;
}
static inline int** input_matrix(const cJSON* values,int* size,int** cols) {
    *size=cJSON_GetArraySize(values); int** out=calloc((size_t)(*size+1),sizeof(int*)); *cols=calloc((size_t)(*size+1),sizeof(int)); if(!out || !*cols) abort();
    for(int i=0;i<*size;i++) out[i]=input_ints(cJSON_GetArrayItem(values,i),&(*cols)[i]); return out;
}
static inline char** input_chars(const cJSON* values,int* size,int** cols) {
    char** out=input_strings(values,size); *cols=calloc((size_t)(*size+1),sizeof(int)); if(!*cols) abort();
    for(int i=0;i<*size;i++) (*cols)[i]=(int)strlen(out[i]); return out;
}
static inline ListNode** input_lists(const cJSON* values,int* size) {
    *size=cJSON_GetArraySize(values); ListNode** out=calloc((size_t)(*size+1),sizeof(ListNode*)); if(!out) abort();
    for(int i=0;i<*size;i++) out[i]=input_list(cJSON_GetArrayItem(values,i)); return out;
}
static inline cJSON* output_strings(char** values,int size) {
    if(size<0 || size>100000 || (size && !values)) abort(); cJSON* out=cJSON_CreateArray();
    for(int i=0;i<size;i++) cJSON_AddItemToArray(out,cJSON_CreateString(values[i])); return out;
}
static inline cJSON* output_matrix(int** values,int size,int* cols) {
    if(size<0 || size>100000 || (size && (!values || !cols))) abort(); cJSON* out=cJSON_CreateArray();
    for(int i=0;i<size;i++) { if(cols[i]<0 || cols[i]>100000) abort(); cJSON_AddItemToArray(out,output_ints(values[i],cols[i])); } return out;
}
static inline cJSON* output_groups(char*** values,int size,int* cols) {
    if(size<0 || size>100000 || (size && (!values || !cols))) abort(); cJSON* out=cJSON_CreateArray();
    for(int i=0;i<size;i++) cJSON_AddItemToArray(out,output_strings(values[i],cols[i])); return out;
}
static inline ListNode* list_at(ListNode* node,int index) { while(index-- && node) node=node->next; return node; }
static inline bool list_contains(ListNode* head,ListNode* node) { for(int i=0;head && i<100000;i++,head=head->next) if(head==node) return true; return false; }
static inline TreeNode** tree_nodes(TreeNode* root,int* size) {
    TreeNode** nodes=calloc(100001,sizeof(TreeNode*)); if(!nodes) abort(); *size=0; if(root) nodes[(*size)++]=root;
    for(int i=0;i<*size;i++) { TreeNode* n=nodes[i]; TreeNode* children[2]={n->left,n->right};
        for(int j=0;j<2;j++) if(children[j]) { if(*size>=100000) abort(); for(int k=0;k<*size;k++) if(nodes[k]==children[j]) abort(); nodes[(*size)++]=children[j]; } }
    return nodes;
}
static inline TreeNode* tree_find(TreeNode* root,int value) { int size=0; TreeNode** nodes=tree_nodes(root,&size); TreeNode* result=NULL; for(int i=0;i<size;i++) if(nodes[i]->val==value) result=nodes[i]; free(nodes); return result; }
static inline bool tree_contains(TreeNode* root,TreeNode* node) { int size=0; TreeNode** nodes=tree_nodes(root,&size); bool found=false; for(int i=0;i<size;i++) if(nodes[i]==node) found=true; free(nodes); return found; }
static inline cJSON* output_flat(TreeNode* root,TreeNode** original,int size) {
    cJSON* out=cJSON_CreateArray(); int count=0;
    for(;root;root=root->right) { if(root->left || ++count>size) abort(); bool found=false;
        for(int i=0;i<size;i++) if(original[i]==root) {original[i]=NULL;found=true;break;} if(!found) abort(); cJSON_AddItemToArray(out,output_int(root->val)); }
    if(count!=size) abort(); return out;
}
static inline Node** random_nodes(Node* head,int* size) {
    Node** nodes=calloc(100001,sizeof(Node*)); if(!nodes) abort(); *size=0;
    for(;head;head=head->next) { if(*size>=100000) abort(); for(int i=0;i<*size;i++) if(nodes[i]==head) abort(); nodes[(*size)++]=head; } return nodes;
}
static inline Node* input_random(const cJSON* values) {
    int size=cJSON_GetArraySize(values); Node** nodes=calloc((size_t)(size+1),sizeof(Node*)); if(!nodes) abort();
    for(int i=0;i<size;i++) {nodes[i]=calloc(1,sizeof(Node)); if(!nodes[i]) abort(); nodes[i]->val=(int)cJSON_GetNumberValue(cJSON_GetArrayItem(cJSON_GetArrayItem(values,i),0));}
    for(int i=0;i<size;i++) {nodes[i]->next=nodes[i+1]; const cJSON* r=cJSON_GetArrayItem(cJSON_GetArrayItem(values,i),1); if(!cJSON_IsNull(r)) {int n=(int)cJSON_GetNumberValue(r); if(n<0 || n>=size) abort(); nodes[i]->random=nodes[n];}}
    Node* head=nodes[0]; free(nodes); return head;
}
static inline cJSON* output_random(Node* head) {
    int size=0; Node** nodes=random_nodes(head,&size); cJSON* out=cJSON_CreateArray();
    for(int i=0;i<size;i++) {cJSON* row=cJSON_CreateArray(); cJSON_AddItemToArray(row,output_int(nodes[i]->val)); cJSON* index=cJSON_CreateNull();
        if(nodes[i]->random) {int j=0; while(j<size && nodes[j]!=nodes[i]->random) j++; if(j==size) abort(); cJSON_Delete(index); index=output_int(j);} cJSON_AddItemToArray(row,index); cJSON_AddItemToArray(out,row);}
    free(nodes); return out;
}
#endif
