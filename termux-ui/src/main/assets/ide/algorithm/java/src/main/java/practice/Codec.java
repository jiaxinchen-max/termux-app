package practice;

import com.google.gson.*;
import com.google.gson.reflect.TypeToken;
import java.lang.reflect.*;
import java.util.*;

/** Private invocation boundary: solutions receive typed arguments, never serialized cases. */
final class Codec {
    private static Object input(String kind, JsonElement value) {
        switch (kind) {
            case "I": return value.getAsInt();
            case "D": return value.getAsDouble();
            case "B": return value.getAsBoolean();
            case "S": return value.getAsString();
            case "A": return IO.GSON.fromJson(value, int[].class);
            case "M": return IO.GSON.fromJson(value, int[][].class);
            case "SA": return IO.GSON.fromJson(value, String[].class);
            case "LS": return IO.GSON.fromJson(value, new TypeToken<List<String>>(){}.getType());
            case "CA": {
                JsonArray rows=value.getAsJsonArray(); char[][] out=new char[rows.size()][];
                for(int i=0;i<out.length;i++) out[i]=rows.get(i).getAsString().toCharArray(); return out;
            }
            case "L": return IO.list(value.getAsJsonArray());
            case "T": return IO.tree(value.getAsJsonArray());
            case "LA": {
                JsonArray lists=value.getAsJsonArray(); ListNode[] out=new ListNode[lists.size()];
                for(int i=0;i<out.length;i++) out[i]=IO.list(lists.get(i).getAsJsonArray()); return out;
            }
            case "R": {
                JsonArray values=value.getAsJsonArray(); Node[] nodes=new Node[values.size()];
                for(int i=0;i<nodes.length;i++) nodes[i]=new Node(values.get(i).getAsJsonArray().get(0).getAsInt());
                for(int i=0;i<nodes.length;i++) {if(i+1<nodes.length) nodes[i].next=nodes[i+1]; JsonElement random=values.get(i).getAsJsonArray().get(1); if(!random.isJsonNull()) nodes[i].random=nodes[random.getAsInt()];}
                return nodes.length==0?null:nodes[0];
            }
            default: throw new IllegalArgumentException("Unknown argument type: "+kind);
        }
    }

    private static Object[] inputs(JsonArray params, JsonArray values) {
        Object[] args=new Object[params.size()];
        for(int i=0;i<args.length;i++) args[i]=input(params.get(i).getAsJsonObject().get("kind").getAsString(),values.get(i)); return args;
    }

    private static Method method(Class<?> owner,String name) throws Exception {
        for(Method method:owner.getDeclaredMethods()) if(method.getName().equals(name)) {method.setAccessible(true);return method;}
        throw new NoSuchMethodException(name);
    }

    private static Object construct(Class<?> owner,Object[] args) throws Exception {
        for(Constructor<?> ctor:owner.getDeclaredConstructors()) if(ctor.getParameterCount()==args.length) {ctor.setAccessible(true); return ctor.newInstance(args);}
        throw new NoSuchMethodException(owner.getName());
    }

    private static <T> Set<T> identitySet() {return Collections.newSetFromMap(new IdentityHashMap<>());}
    private static List<ListNode> nodes(ListNode head) {
        List<ListNode> out=new ArrayList<>(); Set<ListNode> seen=identitySet();
        for(;head!=null;head=head.next) {if(!seen.add(head)) throw new IllegalArgumentException("List cycle"); out.add(head);} return out;
    }
    private static Set<TreeNode> treeNodes(TreeNode root) {
        Set<TreeNode> seen=identitySet(); List<TreeNode> pending=new ArrayList<>(); pending.add(root);
        for(int i=0;i<pending.size();i++) {TreeNode n=pending.get(i); if(n==null) continue; if(!seen.add(n)) throw new IllegalArgumentException("Tree cycle"); pending.add(n.left);pending.add(n.right);} return seen;
    }
    private static TreeNode find(TreeNode root,int value) {for(TreeNode node:treeNodes(root)) if(node.val==value) return node; return null;}
    private static List<Node> randomNodes(Node head) {
        List<Node> out=new ArrayList<>(); Set<Node> seen=identitySet();
        for(;head!=null;head=head.next) {if(!seen.add(head)) throw new IllegalArgumentException("Random list cycle");out.add(head);} return out;
    }
    private static JsonElement output(String kind,Object answer) {
        if(kind.equals("L")) return IO.outList((ListNode)answer);
        if(kind.equals("T")) return IO.outTree((TreeNode)answer);
        if(kind.equals("R")) {
            List<Node> nodes=randomNodes((Node)answer); JsonArray out=new JsonArray();
            for(Node node:nodes) {JsonArray row=new JsonArray(); row.add(node.val); if(node.random==null) row.add(JsonNull.INSTANCE); else {int i=nodes.indexOf(node.random); if(i<0) throw new IllegalArgumentException("Foreign random node");row.add(i);}out.add(row);} return out;
        }
        return IO.out(answer);
    }

    static JsonElement run(String selected, JsonObject problem, JsonArray values) throws Exception {
        JsonObject api=problem.getAsJsonObject("api"); String owner=api.get("owner").getAsString();
        Class<?> type=Class.forName("challenges."+selected+"."+owner);
        if(!owner.equals("Solution")) {
            JsonObject operations=values.get(0).getAsJsonObject(); JsonArray ops=operations.getAsJsonArray("ops"), args=operations.getAsJsonArray("args");
            Object instance=construct(type,inputs(api.getAsJsonArray("constructor"),args.get(0).getAsJsonArray()));
            JsonArray out=new JsonArray();out.add(JsonNull.INSTANCE);
            for(int i=1;i<ops.size();i++) {
                String name=ops.get(i).getAsString(); JsonObject spec=null;
                for(JsonElement candidate:api.getAsJsonArray("methods")) if(candidate.getAsJsonObject().get("name").getAsString().equals(name)) spec=candidate.getAsJsonObject();
                if(spec==null) throw new IllegalArgumentException("Unknown operation");
                Object result=method(type,name).invoke(instance,inputs(spec.getAsJsonArray("params"),args.get(i).getAsJsonArray()));
                out.add(output(spec.get("returns").getAsString(),result));
            }
            return out;
        }
        int number=problem.get("id").getAsInt(); JsonArray params=api.getAsJsonArray("params");
        // LCA values encode identities within the root tree; they are not separate trees.
        Object[] args;
        if(number==236) {TreeNode root=IO.tree(values.get(0).getAsJsonArray());args=new Object[]{root,find(root,values.get(1).getAsInt()),find(root,values.get(2).getAsInt())};}
        else args=inputs(params,values);
        List<ListNode> cycleNodes=null;
        if(number==141 || number==142) {cycleNodes=nodes((ListNode)args[0]);int pos=values.get(1).getAsInt();if(pos>=0) cycleNodes.get(cycleNodes.size()-1).next=cycleNodes.get(pos);}
        if(number==160) {
            int a=values.get(2).getAsInt(),b=values.get(3).getAsInt();
            if(a>=0 && b>=0) {ListNode shared=nodes((ListNode)args[0]).get(a); if(b==0) args[1]=shared;else nodes((ListNode)args[1]).get(b-1).next=shared;}
        }
        Set<TreeNode> originalTree=number==114?treeNodes((TreeNode)args[0]):null;
        List<Node> originalRandom=number==138?randomNodes((Node)args[0]):null;
        Object result=method(type,api.get("name").getAsString()).invoke(construct(type,new Object[0]),args);
        if(number==142) {if(result==null) return IO.out(-1);int index=cycleNodes.indexOf(result);if(index<0) throw new IllegalArgumentException("Foreign cycle node");return IO.out(index);}
        if(number==160) {if(result!=null && (!nodes((ListNode)args[0]).contains(result)||!nodes((ListNode)args[1]).contains(result))) throw new IllegalArgumentException("Foreign intersection");return result==null?JsonNull.INSTANCE:IO.out(((ListNode)result).val);}
        if(number==236) {if(result!=null && !treeNodes((TreeNode)args[0]).contains(result)) throw new IllegalArgumentException("Foreign ancestor");return result==null?JsonNull.INSTANCE:IO.out(((TreeNode)result).val);}
        if(number==138) for(Node node:randomNodes((Node)result)) if(originalRandom.contains(node)) throw new IllegalArgumentException("Copy shares original nodes");
        if(number==114) {
            JsonArray out=new JsonArray();for(TreeNode node=(TreeNode)args[0];node!=null;node=node.right) {if(node.left!=null || !originalTree.remove(node)) throw new IllegalArgumentException("Invalid flattened tree");out.add(node.val);}if(!originalTree.isEmpty()) throw new IllegalArgumentException("Lost tree nodes");return out;
        }
        String returns=api.get("returns").getAsString();
        if(returns.equals("V")) return output(params.get(0).getAsJsonObject().get("kind").getAsString(),args[0]);
        return output(returns,result);
    }
}
