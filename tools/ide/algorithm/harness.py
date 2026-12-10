"""Generate private native adapters; these are never part of student solution files."""
from api import CPP_TYPES


def cpp_input(kind, expression):
    if kind in ('L','T','R'):
        return {'L':'input_list','T':'input_tree','R':'input_random'}[kind]+'('+expression+')'
    if kind=='LA': return 'input_lists('+expression+')'
    if kind=='CA': return 'input_chars('+expression+')'
    return expression+'.get<'+CPP_TYPES[kind]+'>()'


def cpp_output(kind, expression):
    return {'L':'output_list','T':'output_tree','R':'output_random'}.get(kind,'json')+'('+expression+')'


def cpp(number, value):
    lines=['#include "practice.hpp"', f'#include "../../solutions/p{number:04d}.cpp"', '', 'json run_case(const json& input) {']
    if value['owner']!='Solution':
        owner=value['owner']
        args=', '.join(cpp_input(p['kind'],f'input.at(0).at("args").at(0).at({i})') for i,p in enumerate(value['constructor']))
        lines += [f'    {owner} obj{{{args}}};', '    json out=json::array({nullptr});',
                  '    const auto& ops=input.at(0).at("ops"); const auto& args=input.at(0).at("args");',
                  '    for (size_t i=1;i<ops.size();i++) {']
        for i,m in enumerate(value['methods']):
            args=', '.join(cpp_input(p['kind'],f'args.at(i).at({j})') for j,p in enumerate(m['params']))
            call='obj.'+m['name']+'('+args+')'
            lines.append('        '+('if' if i==0 else 'else if')+f' (ops.at(i)=="{m["name"]}") {{ '+(call+'; out.push_back(nullptr);' if m['returns']=='V' else 'out.push_back('+call+');')+' }')
        lines += ['        else throw std::runtime_error("Unknown operation");','    }','    return out;','}']
        return '\n'.join(lines)+'\n'
    for i,p in enumerate(value['params']):
        if number==236 and i>0:
            expression=f'tree_find(root,input.at({i}).get<int>())'
        else: expression=cpp_input(p['kind'],f'input.at({i})')
        lines.append(f'    auto {p["name"]} = {expression};')
    if number in (141,142): lines += ['    auto nodes=list_nodes(head);','    int pos=input.at(1).get<int>(); if(pos>=0) nodes.back()->next=nodes.at(pos);']
    if number==160: lines += ['    int a=input.at(2).get<int>(),b=input.at(3).get<int>();', '    if(a>=0 && b>=0) { auto shared=list_at(headA,a); if(b==0) headB=shared; else list_at(headB,b-1)->next=shared; }']
    if number==114: lines += ['    auto original=tree_nodes(root);']
    if number==138: lines += ['    auto original=random_nodes(head);']
    call='obj.'+value['name']+'('+', '.join(p['name'] for p in value['params'])+')'
    lines.append('    Solution obj;')
    if value['returns']=='V':
        lines.append('    '+call+';')
        expr=value['params'][0]['name'];kind=value['params'][0]['kind']
        if number==114: lines.append('    return output_flat(root,original);')
        else: lines.append('    return '+cpp_output(kind,expr)+';')
    else:
        lines.append('    auto answer = '+call+';')
        if number==142: lines.append('    if(!answer) return -1; for(size_t i=0;i<nodes.size();i++) if(nodes[i]==answer) return i; throw std::runtime_error("Returned foreign cycle node");')
        elif number in (160,236):
            if number==160: lines.append('    if(answer && (!list_contains(headA,answer) || !list_contains(headB,answer))) throw std::runtime_error("Returned foreign intersection");')
            else: lines.append('    if(answer && !tree_nodes(root).count(answer)) throw std::runtime_error("Returned foreign ancestor");')
            lines.append('    return answer ? json(answer->val) : json(nullptr);')
        elif number==138: lines.append('    for(auto node:random_nodes(answer)) if(original.count(node)) throw std::runtime_error("Copy shares original nodes"); return output_random(answer);')
        else: lines.append('    return '+cpp_output(value['returns'],'answer')+';')
    return '\n'.join(lines+['}'])+'\n'


def c_args(params, returns=None):
    args=[]
    for p in params:
        k,n=p['kind'],p['name'];args.append(n)
        if k in ('A','M','CA','SA','LS','LA'): args.append(n+'Size')
        if k in ('M','CA'): args.append(n+'ColSize')
    if returns in ('A','LI','LS','M','LLI','LLS'): args.append('&returnSize')
    if returns in ('M','LLI','LLS'): args.append('&returnColumnSizes')
    return ', '.join(args)


def c_input(p, expr):
    k,n=p['kind'],p['name']
    if k in ('I','B','D'): return [f'    {dict(I="int",B="bool",D="double")[k]} {n} = ({dict(I="int",B="bool",D="double")[k]})cJSON_GetNumberValue({expr});']
    if k=='S': return [f'    char* {n} = cJSON_GetStringValue({expr});']
    if k in ('L','T','R'): return [f'    {dict(L="ListNode",T="TreeNode",R="Node")[k]}* {n} = '+dict(L='input_list',T='input_tree',R='input_random')[k]+f'({expr});']
    if k in ('A','SA','LS','LA'):
        typ,fn={'A':('int*','input_ints'),'SA':('char**','input_strings'),'LS':('char**','input_strings'),'LA':('ListNode**','input_lists')}[k]
        return [f'    int {n}Size=0; {typ} {n}={fn}({expr}, &{n}Size);']
    typ,fn=('int**','input_matrix') if k=='M' else ('char**','input_chars')
    return [f'    int {n}Size=0, *{n}ColSize=NULL; {typ} {n}={fn}({expr}, &{n}Size, &{n}ColSize);']


def c_output(k,n,size='returnSize',cols='returnColumnSizes'):
    return {'I':f'output_int({n})','B':f'output_bool({n})','D':f'cJSON_CreateNumber({n})','S':f'cJSON_CreateString({n} ? {n} : "")',
            'A':f'output_ints({n},{size})','LI':f'output_ints({n},{size})', 'M':f'output_matrix({n},{size},{cols})','LLI':f'output_matrix({n},{size},{cols})',
            'LS':f'output_strings({n},{size})','LLS':f'output_groups({n},{size},{cols})','L':f'output_list({n})','T':f'output_tree({n})','R':f'output_random({n})'}[k]


def c(number,value):
    from api import C_RETURNS
    lines=['#include "practice.h"', f'#include "../../solutions/p{number:04d}.c"', '', 'cJSON* run_case(const cJSON* input) {']
    if value['owner']!='Solution':
        lines+=['    const cJSON *spec=cJSON_GetArrayItem(input,0), *ops=cJSON_GetObjectItemCaseSensitive(spec,"ops"), *args=cJSON_GetObjectItemCaseSensitive(spec,"args");']
        for i,p in enumerate(value['constructor']): lines+=c_input(p,f'cJSON_GetArrayItem(cJSON_GetArrayItem(args,0),{i})')
        lines += [f'    {value["owner"]}* obj={value["cPrefix"]}Create({c_args(value["constructor"])});','    cJSON* out=cJSON_CreateArray(); cJSON_AddItemToArray(out,cJSON_CreateNull());',
                  '    for(int i=1;i<cJSON_GetArraySize(ops);i++) { const char* op=cJSON_GetStringValue(cJSON_GetArrayItem(ops,i));']
        for i,m in enumerate(value['methods']):
            lines.append('        '+('if' if i==0 else 'else if')+f' (strcmp(op,"{m["name"]}")==0) {{')
            for j,p in enumerate(m['params']): lines+=c_input(p,f'cJSON_GetArrayItem(cJSON_GetArrayItem(args,i),{j})')
            call=value['cPrefix']+m['name'][0].upper()+m['name'][1:]+'(obj'+(', '+c_args(m['params']) if m['params'] else '')+')'
            if m['returns']=='V': lines.append('    '+call+'; cJSON_AddItemToArray(out,cJSON_CreateNull());')
            else: lines.append('    cJSON_AddItemToArray(out,'+c_output(m['returns'],call)+');')
            lines.append('        }')
        lines+=['        else abort();','    }',f'    {value["cPrefix"]}Free(obj); return out;','}']
        return '\n'.join(lines)+'\n'
    for i,p in enumerate(value['params']):
        if number==236 and i>0: lines.append(f'    TreeNode* {p["name"]}=tree_find(root,(int)cJSON_GetNumberValue(cJSON_GetArrayItem(input,{i})));')
        else: lines+=c_input(p,f'cJSON_GetArrayItem(input,{i})')
    if number in (141,142): lines+=['    int nodeCount=cJSON_GetArraySize(cJSON_GetArrayItem(input,0)); ListNode** nodes=calloc((size_t)(nodeCount+1),sizeof(ListNode*));',
                                  '    ListNode* node=head; for(int i=0;i<nodeCount;i++) {nodes[i]=node;node=node->next;}',
                                  '    int pos=(int)cJSON_GetNumberValue(cJSON_GetArrayItem(input,1)); if(pos>=0) nodes[nodeCount-1]->next=nodes[pos];']
    if number==160: lines+=['    int a=(int)cJSON_GetNumberValue(cJSON_GetArrayItem(input,2)),b=(int)cJSON_GetNumberValue(cJSON_GetArrayItem(input,3));',
                           '    if(a>=0 && b>=0) {ListNode* shared=list_at(headA,a); if(b==0) headB=shared; else list_at(headB,b-1)->next=shared;}']
    if number==114: lines+=['    int originalSize=0; TreeNode** original=tree_nodes(root,&originalSize);']
    if number==138: lines+=['    int originalSize=0; Node** original=random_nodes(head,&originalSize);']
    lines+=['    int returnSize=0, *returnColumnSizes=NULL;']
    call=value['name']+'('+c_args(value['params'],value['returns'])+')'
    if value['returns']=='V':
        lines.append('    '+call+';')
        p=value['params'][0]; n=p['name'];k=p['kind']
        if number==114: lines.append('    return output_flat(root,original,originalSize);')
        else: lines.append('    return '+c_output(k,n,n+'Size',n+'ColSize')+';')
    else:
        lines.append('    '+C_RETURNS[value['returns']]+' answer='+call+';')
        if number==142: lines.append('    if(!answer) return output_int(-1); for(int i=0;i<nodeCount;i++) if(answer==nodes[i]) return output_int(i); abort();')
        elif number in (160,236):
            if number==160: lines.append('    if(answer && (!list_contains(headA,answer)||!list_contains(headB,answer))) abort();')
            else: lines.append('    if(answer && !tree_contains(root,answer)) abort();')
            lines.append('    return answer ? output_int(answer->val) : cJSON_CreateNull();')
        elif number==138: lines.append('    int copySize=0; Node** copy=random_nodes(answer,&copySize); for(int i=0;i<copySize;i++) for(int j=0;j<originalSize;j++) if(copy[i]==original[j]) abort(); return output_random(answer);')
        else: lines.append('    return '+c_output(value['returns'],'answer')+';')
    return '\n'.join(lines+['}'])+'\n'
