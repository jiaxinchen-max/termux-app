package com.termux.ide.plugin.api;

import android.content.res.Configuration;

/** Optional original AAPT configuration and values. Only bounded snapshots and immutable results cross. */
public interface ResourcePlugin {
    /** Strongest matching configuration first; nonmatching configurations are omitted. */
    Selection order(Configuration requested, String[] qualifiers);

    /** Original AAPT tables over selected, bounded values XML snapshots. Old payloads return null. */
    default Snapshot compile(Configuration requested,java.util.Map<String,String> files)throws java.io.IOException{return null;}
    interface Snapshot {
        java.util.Map<String,String> values();
        /** Null means this reference is outside the scalar surface, never an invented resource ID. */
        Value resolve(String reference)throws java.io.IOException;
        String[] stringArray(String reference)throws java.io.IOException;
    }
    /** Explicit capability: no cross-host default-method implementation is required. */
    interface StyleSnapshot extends Snapshot {
        java.util.Map<String,Style> styles();
    }
    interface ModuleCompiler extends ResourcePlugin {
        ModuleSnapshot compileModule(Configuration requested,String namespace,java.util.Map<String,String> files)throws java.io.IOException;
    }
    interface ModuleSnapshot extends StyleSnapshot { String namespace(); }
    interface LinkedCompiler extends ModuleCompiler {
        ModuleSnapshot compileLinked(Configuration requested,String namespace,java.util.Map<String,String> files,java.io.File frameworkTable)throws java.io.IOException;
    }
    interface PackageCompiler extends ModuleCompiler {
        ModuleSnapshot compilePackages(Configuration requested,String namespace,java.util.Map<String,String> files,java.util.List<PackageValues> packages)throws java.io.IOException;
    }
    interface LinkedPackageCompiler extends LinkedCompiler,PackageCompiler {
        ModuleSnapshot compileLinkedPackages(Configuration requested,String namespace,java.util.Map<String,String> files,java.util.List<PackageValues> packages,java.io.File frameworkTable)throws java.io.IOException;
    }
    interface RegistryCompiler extends LinkedPackageCompiler {
        TableRegistry openRegistry();
    }
    /** One designer owns this registry. Closing releases retained tables; published snapshots stay immutable. */
    interface TableRegistry extends AutoCloseable {
        ModuleSnapshot compile(String modelIdentity, Configuration requested, String namespace,
            java.util.Map<String,String> files, java.util.List<PackageValues> packages, java.io.File frameworkTable)
            throws java.io.IOException;
        @Override void close();
    }
    final class PackageValues {
        public final String id,namespace;public final boolean source;
        public final java.util.Map<String,String> files;
        private final String archive;
        public PackageValues(String id,String namespace,boolean source,java.util.Map<String,String> files){
            this(id,namespace,source,files,new org.json.JSONObject(files));
        }
        public PackageValues(String id,String namespace,boolean source,java.util.Map<String,String> files,org.json.JSONObject archiveFiles){
            this.id=id;this.namespace=namespace;this.source=source;
            this.files=java.util.Collections.unmodifiableMap(new java.util.LinkedHashMap<>(files));
            this.archive=archiveFiles.toString();
        }
        public org.json.JSONObject archiveFiles()throws org.json.JSONException{return new org.json.JSONObject(archive);}
    }
    /** IDs come exclusively from a linked table; source-only resources still return zero. */
    interface LinkedSnapshot extends ModuleSnapshot {
        int resourceId(String reference)throws java.io.IOException;
        String resourceName(int id);
        Value resolveId(int id)throws java.io.IOException;
    }
    /** Package ownership adapter only; resource syntax and lookup stay in the original AAPT code. */
    final class Namespace {
        private Namespace(){}
        public static boolean valid(String value){return value!=null&&value.length()<=255&&!value.equals("android")&&(value.isEmpty()||value.matches("[A-Za-z_][A-Za-z0-9_]*(?:\\.[A-Za-z_][A-Za-z0-9_]*)*"));}
        public static String local(String namespace,String reference){
            if(namespace==null||namespace.isEmpty()||reference==null)return reference;
            for(String marker:new String[]{"@+","@","?"}){String prefix=marker+namespace+":";if(reference.startsWith(prefix))return marker+reference.substring(prefix.length());}
            return reference;
        }
    }
    final class Style {
        public final String parent;public final boolean parentInferred;
        public final java.util.Map<String,Value> items;
        public Style(String parent,boolean parentInferred,java.util.Map<String,Value> items){this.parent=parent;this.parentInferred=parentInferred;this.items=java.util.Collections.unmodifiableMap(new java.util.LinkedHashMap<>(items));}
    }
    final class Value {
        public final String text;public final boolean literalString;
        public Value(String text,boolean literalString){this.text=text;this.literalString=literalString;}
    }
    final class Selection {
        public final int[] order;
        public final int[] invalid;
        public Selection(int[] order, int[] invalid) { this.order=order.clone(); this.invalid=invalid.clone(); }
    }
}
