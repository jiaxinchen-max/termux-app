#ifndef ALGORITHM_TYPES_HPP
#define ALGORITHM_TYPES_HPP
#include <algorithm>
#include <iostream>
#include <map>
#include <queue>
#include <set>
#include <stack>
#include <stdexcept>
#include <string>
#include <unordered_map>
#include <unordered_set>
#include <vector>
using namespace std;
struct ListNode {
    int val; ListNode *next;
    ListNode(int value=0, ListNode* node=nullptr): val(value), next(node) {}
};
struct TreeNode {
    int val; TreeNode *left, *right;
    TreeNode(int value=0, TreeNode* l=nullptr, TreeNode* r=nullptr): val(value), left(l), right(r) {}
};
struct Node { int val; Node *next=nullptr, *random=nullptr; explicit Node(int value): val(value) {} };
#endif
