package practice;

import com.google.gson.*;
import java.util.*;

/** Internal case codec; student solutions use ordinary Java values and node classes. */
public final class IO {
    public static final Gson GSON = new GsonBuilder().serializeNulls().disableHtmlEscaping().create();
    private IO() { }
    public static JsonElement out(Object value) { return GSON.toJsonTree(value); }

    public static ListNode list(JsonArray input) {
        ListNode dummy = new ListNode(0), tail = dummy;
        for (JsonElement value : input) {
            tail.next = new ListNode(value.getAsInt());
            tail = tail.next;
        }
        return dummy.next;
    }

    public static JsonArray outList(ListNode node) {
        JsonArray values = new JsonArray();
        Set<ListNode> seen = Collections.newSetFromMap(new IdentityHashMap<>());
        while (node != null) {
            if (!seen.add(node)) throw new IllegalArgumentException("Output list contains a cycle");
            values.add(node.val);
            node = node.next;
        }
        return values;
    }

    public static TreeNode tree(JsonArray values) {
        if (values.isEmpty() || values.get(0).isJsonNull()) return null;
        TreeNode root = new TreeNode(values.get(0).getAsInt());
        ArrayDeque<TreeNode> queue = new ArrayDeque<>();
        queue.add(root);
        int index = 1;
        while (!queue.isEmpty() && index < values.size()) {
            TreeNode node = queue.remove();
            JsonElement left = values.get(index++);
            if (!left.isJsonNull()) { node.left = new TreeNode(left.getAsInt()); queue.add(node.left); }
            if (index < values.size()) {
                JsonElement right = values.get(index++);
                if (!right.isJsonNull()) { node.right = new TreeNode(right.getAsInt()); queue.add(node.right); }
            }
        }
        return root;
    }

    public static JsonArray outTree(TreeNode root) {
        JsonArray result = new JsonArray();
        if (root == null) return result;
        ArrayList<TreeNode> queue = new ArrayList<>();
        Set<TreeNode> seen = Collections.newSetFromMap(new IdentityHashMap<>());
        queue.add(root);
        for (int i = 0; i < queue.size(); i++) {
            TreeNode node = queue.get(i);
            if (node == null) { result.add(JsonNull.INSTANCE); continue; }
            if (!seen.add(node)) throw new IllegalArgumentException("Output tree contains a cycle");
            result.add(node.val);
            queue.add(node.left); queue.add(node.right);
        }
        while (!result.isEmpty() && result.get(result.size() - 1).isJsonNull()) result.remove(result.size() - 1);
        return result;
    }
}
