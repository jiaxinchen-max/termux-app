#ifndef ALGORITHM_PRACTICE_HPP
#define ALGORITHM_PRACTICE_HPP
#include "json.hpp"
#include "types.hpp"
using json = nlohmann::json;
inline ListNode *input_list(const json& values) {
    ListNode dummy(0), *tail = &dummy;
    for (const auto& value : values) { tail->next = new ListNode(value.get<int>()); tail = tail->next; }
    return dummy.next;
}
inline json output_list(const ListNode *node) {
    json result = json::array();
    std::unordered_set<const ListNode *> seen;
    for (; node; node = node->next) {
        if (!seen.insert(node).second) throw std::runtime_error("输出链表存在环");
        result.push_back(node->val);
    }
    return result;
}
inline TreeNode *input_tree(const json& values) {
    if (values.empty() || values.at(0).is_null()) return nullptr;
    TreeNode *root = new TreeNode(values.at(0).get<int>());
    std::queue<TreeNode *> pending;
    pending.push(root);
    std::size_t index = 1;
    while (!pending.empty() && index < values.size()) {
        TreeNode *node = pending.front(); pending.pop();
        for (TreeNode **child : {&node->left, &node->right}) {
            if (index == values.size()) break;
            const auto& value = values.at(index++);
            if (!value.is_null()) { *child = new TreeNode(value.get<int>()); pending.push(*child); }
        }
    }
    return root;
}
inline json output_tree(const TreeNode *root) {
    json result = json::array();
    if (!root) return result;
    std::vector<const TreeNode *> pending{root};
    std::unordered_set<const TreeNode *> seen;
    for (std::size_t i = 0; i < pending.size(); i++) {
        const TreeNode *node = pending[i];
        if (!node) { result.push_back(nullptr); continue; }
        if (!seen.insert(node).second) throw std::runtime_error("输出树存在环");
        result.push_back(node->val); pending.push_back(node->left); pending.push_back(node->right);
    }
    while (!result.empty() && result.back().is_null()) result.erase(result.end() - 1);
    return result;
}
json run_case(const json& input);

inline vector<ListNode*> list_nodes(ListNode* head) {
    vector<ListNode*> nodes; unordered_set<ListNode*> seen;
    for(;head;head=head->next) { if(!seen.insert(head).second) throw runtime_error("Cycle"); nodes.push_back(head); }
    return nodes;
}
inline ListNode* list_at(ListNode* head,int index) { while(index-- && head) head=head->next; return head; }
inline bool list_contains(ListNode* head,ListNode* node) { auto nodes=list_nodes(head); return find(nodes.begin(),nodes.end(),node)!=nodes.end(); }
inline unordered_set<TreeNode*> tree_nodes(TreeNode* root) {
    unordered_set<TreeNode*> seen; vector<TreeNode*> nodes{root};
    for(size_t i=0;i<nodes.size();i++) { auto n=nodes[i]; if(!n) continue;
        if(!seen.insert(n).second) throw runtime_error("Cycle in tree"); nodes.push_back(n->left); nodes.push_back(n->right); }
    return seen;
}
inline TreeNode* tree_find(TreeNode* root,int value) { for(auto node:tree_nodes(root)) if(node->val==value) return node; return nullptr; }
inline json output_flat(TreeNode* root,unordered_set<TreeNode*> original) {
    json out=json::array(); for(;root;root=root->right) { if(root->left || !original.erase(root)) throw runtime_error("Invalid flattened tree"); out.push_back(root->val); }
    if(!original.empty()) throw runtime_error("Lost tree nodes"); return out;
}
inline unordered_set<Node*> random_nodes(Node* root) {
    unordered_set<Node*> seen; for(;root;root=root->next) if(!seen.insert(root).second) throw runtime_error("Cycle in random list"); return seen;
}
inline Node* input_random(const json& values) {
    vector<Node*> nodes; for(const auto& v:values) nodes.push_back(new Node(v.at(0).get<int>()));
    for(size_t i=0;i<nodes.size();i++) { if(i+1<nodes.size()) nodes[i]->next=nodes[i+1]; if(!values.at(i).at(1).is_null()) nodes[i]->random=nodes.at(values.at(i).at(1).get<int>()); }
    return nodes.empty()?nullptr:nodes[0];
}
inline json output_random(Node* head) {
    random_nodes(head); vector<Node*> nodes; for(auto n=head;n;n=n->next) nodes.push_back(n);
    json out=json::array(); for(auto n:nodes) {json index=nullptr; if(n->random) { auto it=find(nodes.begin(),nodes.end(),n->random); if(it==nodes.end()) throw runtime_error("Foreign random node"); index=it-nodes.begin(); } out.push_back(json::array({n->val,index}));} return out;
}
inline vector<ListNode*> input_lists(const json& values) { vector<ListNode*> out; for(const auto& v:values) out.push_back(input_list(v)); return out; }
inline vector<vector<char>> input_chars(const json& values) { vector<vector<char>> out; for(const auto& v:values) {string row=v.get<string>(); out.emplace_back(row.begin(),row.end());} return out; }
#endif
