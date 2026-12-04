package com.termux.ide.plugin.api;

import android.content.Context;
import android.view.View;
import android.view.ViewGroup;
import java.io.IOException;
import java.util.*;
import org.w3c.dom.Element;

/** Optional original inflater over an already selected/expanded render snapshot. UI thread only. */
public interface LayoutInflaterPlugin {
    View inflate(Context context, Node root, Callbacks callbacks) throws IOException;
    /** 0: flat snapshots; 1: selected include/merge resource boundaries. */
    default int resourcesProtocol(){return 0;}

    final class Node {
        public static final int VIEW=0, INCLUDE=1, MERGE=2;
        public final int kind;
        public final Element element;
        public final String sourcePath, resourceName;
        public final boolean platform;
        public final List<Node> children;
        public Node(Element element,String sourcePath,String resourceName,boolean platform,List<Node> children){
            this(element,sourcePath,resourceName,platform,children,VIEW);
        }
        public Node(Element element,String sourcePath,String resourceName,boolean platform,List<Node> children,int kind){
            this.kind=kind;this.element=element;this.sourcePath=sourcePath;this.resourceName=resourceName;this.platform=platform;
            this.children=Collections.unmodifiableList(new ArrayList<>(children));
        }
    }
    /** The SDK constructor supplied defaults before the original model is first bound. */
    interface NativeDefaults extends Callbacks {
        boolean nativeDefaults(Node node);
    }
    interface Callbacks {
        View create(Node node,ViewGroup parent);
        void prepare(Node node,View view);
        /** Null rejects this node before visiting its children. No native insertion here. */
        ViewGroup.LayoutParams parameters(Node parentNode,ViewGroup parent,Node node,View view);
        void finish(Node node,View view);
        void discarded(Node node,View view);
    }
}
