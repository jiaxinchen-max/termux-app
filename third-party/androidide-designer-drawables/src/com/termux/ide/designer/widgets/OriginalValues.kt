package com.termux.ide.designer.widgets

import android.content.res.Configuration
import android.util.Xml
import android.util.TypedValue
import com.android.aaptcompiler.*
import com.android.aaptcompiler.android.OriginalResourceSelector
import com.android.aaptcompiler.android.ResValue.DataType
import com.android.utils.ILogger
import com.termux.ide.plugin.api.ResourcePlugin
import java.io.*
import java.util.Collections
import java.util.Locale
import java.util.concurrent.atomic.AtomicReference
import jaxp.xml.stream.XMLInputFactory
import org.xmlpull.v1.XmlPullParser

/** Selected values snapshots use unchanged remotely compiled AAPT TableExtractor/ResourceTable. */
class OriginalValues private constructor(private val table: ResourceTable, private val requested: ConfigDescription, private val names: Set<String>,private val namespace:String,private val framework:OriginalLinkedResources?,private val packages:List<PackageTable>) : ResourcePlugin.LinkedSnapshot {
    private data class PackageTable(val id:String,val namespace:String,val source:Boolean,val table:ResourceTable,val names:Set<String>)
    private val module:com.termux.ide.xml.OriginalModuleResources by lazy {
        object:com.termux.ide.xml.OriginalModuleResources(){
            override fun getResourceTable():com.itsaky.androidide.xml.res.IResourceTable=table
            override fun getFrameworkResourceTable():com.itsaky.androidide.xml.res.IResourceTable?=framework?.table
            override fun getDependencyResourceTables():Set<com.itsaky.androidide.xml.res.IResourceTable> = packages.filter{!it.source}.map{it.table}.toCollection(linkedSetOf())
            override fun getCompileModuleProjects():List<com.termux.ide.xml.OriginalModuleResources> = packages.filter{it.source}.map{scope ->
                object:com.termux.ide.xml.OriginalModuleResources(){
                    override fun getResourceTable():com.itsaky.androidide.xml.res.IResourceTable=scope.table
                    override fun getFrameworkResourceTable():com.itsaky.androidide.xml.res.IResourceTable?=null
                    override fun getDependencyResourceTables():Set<com.itsaky.androidide.xml.res.IResourceTable> = emptySet()
                    override fun getCompileModuleProjects():List<com.termux.ide.xml.OriginalModuleResources> = emptyList()
                }
            }
        }
    }
    private fun qualified(owner:String,name:String):String=if(owner==namespace)name else "@$owner:"+name.removePrefix("@")
    private fun packageTables():List<PackageTable> = listOf(PackageTable("current",namespace,true,table,names))+packages
    private val valueOwners:java.util.IdentityHashMap<Value,String> by lazy {
        java.util.IdentityHashMap<Value,String>().apply {
            fun bind(value:Value?,owner:String){if(value==null||containsKey(value))return;put(value,owner);if(value is ArrayResource)value.elements.forEach{bind(it,owner)};if(value is Style)value.entries.forEach{bind(it.value,owner)}}
            for(scope in packageTables())for(pkg in scope.table.packages)for(type in AaptResourceType.values()){val group=pkg.findGroup(type)?:continue;for(entry in group.findEntries(null){true})for(value in entry.values)bind(value.value,scope.namespace)}
        }
    }
    private fun owner(value:Value):String=valueOwners[value]?:namespace

    private val scalarValues: Map<String,String> by lazy { Collections.unmodifiableMap(linkedMapOf<String,String>().apply {
        for (scope in packageTables()) for (name in scope.names.sorted()) {
            val key=qualified(scope.namespace,name)
            if(containsKey(key))continue
            val value = find(key, linkedSetOf()) ?: continue
            if (value is ArrayResource || value is Style) continue
            encode(value,owner(value))?.let { put(key, it.text) }
        }
    }) }
    override fun namespace():String = namespace
    override fun resourceId(reference:String):Int { return lookup(SdkReferences.tryParseReference(reference)?.reference ?: return 0)?.let { found ->
        if(found.tablePackage.id==null || found.group.id==null || found.entry.id==null)0
        else SdkReferences.resourceId(found.tablePackage.id!!,found.group.id!!,found.entry.id!!)
    } ?: 0 }
    override fun resourceName(id:Int):String? = framework?.ids?.get(id)?.let { named(it) }
    override fun resolveId(id:Int):ResourcePlugin.Value? = framework?.ids?.get(id)?.entry?.let { entry ->
        val value=select(entry) ?: return null
        val resolved=if(value is Reference && !nullReference(value))findReference(value,linkedSetOf("#$id")) else value
        resolved?.let { encode(it) }
    }

    override fun styles(): Map<String,ResourcePlugin.Style> {
        val result=linkedMapOf<String,ResourcePlugin.Style>();var count=0
        for(scope in packageTables())for(localName in scope.names.sorted().filter { it.startsWith("@style/") }) {
            val name=qualified(scope.namespace,localName)
            if(result.containsKey(name))continue
            checkCancelled()
            val style=find(name,linkedSetOf()) as? Style ?: continue
            if(result.size>=128 || style.entries.size>64 || count+style.entries.size>1024)throw IOException("Style snapshot limit")
            count+=style.entries.size
            val items=linkedMapOf<String,ResourcePlugin.Value>()
            for(entry in style.entries) {
                val key=entry.key.name
                val local=key.entry ?: throw IOException("Missing style item name")
                val attribute=if(key.pck.isNullOrEmpty() || key.pck==namespace)local else "${key.pck}:$local"
                if(attribute.length>256)throw IOException("Style attribute limit")
                val value=entry.value ?: continue
                val encoded=if(value is RawString){
                    ResourcePlugin.Value(value.cookedString ?: throw IOException("Missing original cooked style metadata"),true)
                }else encode(value,owner(style)) ?: throw IOException("Unsupported original style item")
                if(encoded.text.length>4096)throw IOException("Style value text limit")
                if(items.put(attribute,encoded)!=null)throw IOException("Duplicate style item: $attribute")
            }
            val parent=style.parent?.let { if(nullReference(it)) "@null" else reference(it,owner(style)) } ?: ""
            result[name]=ResourcePlugin.Style(parent,style.parentInferred,items)
        }
        return Collections.unmodifiableMap(result)
    }
    override fun values(): Map<String,String> = scalarValues
    override fun resolve(reference: String): ResourcePlugin.Value? {
        checkCancelled()
        val info = SdkReferences.tryParseReference(reference) ?: return null
        if (info.reference.name.type !in SCALARS) return null
        return find(reference, linkedSetOf())?.let { encode(it) }
    }
    override fun stringArray(reference: String): Array<String> {
        checkCancelled()
        val info = SdkReferences.tryParseReference(reference) ?: throw IOException("Invalid array reference")
        if (info.reference.name.type != AaptResourceType.ARRAY) throw IOException("Expected array reference")
        val array = find(reference, linkedSetOf()) as? ArrayResource ?: throw IOException("Missing selected string array: $reference")
        if (array.elements.size > 128) throw IOException("String array item limit")
        return array.elements.map { item ->
            val value = if (item is Reference) findReference(item, linkedSetOf(reference),owner(array)) else item
            when (value) {
                is BasicString -> value.ref.value()
                is StyledString -> value.ref.value()
                is RawString -> value.value.value()
                else -> throw IOException("Expected string array item")
            }.also { if (it.length > 4096) throw IOException("String array text limit") }
        }.toTypedArray()
    }
    fun allTables(): List<com.itsaky.androidide.xml.res.IResourceTable> = module.getAllResourceTables().toList()
    fun tableForPackage(name:String,type:AaptResourceType?=null): com.itsaky.androidide.xml.res.IResourceTable? = module.findResourceTableForPackage(name,type)
    fun rawReference(reference:Reference,scope:String=owner(reference)):Value? = findReference(reference,linkedSetOf(),scope)
    fun rawReference(expression:String): Value? = find(expression,linkedSetOf())
    fun select(entry:com.itsaky.androidide.xml.res.IResourceEntry): Value? {
        var selected:ResourceConfigValue?=null
        for(candidate in entry.values.sortedBy { it.config }) {
            if(candidate.product.isNotEmpty() || !candidate.config.match(requested))continue
            if(selected==null || candidate.config.isBetterThan(selected.config,requested))selected=candidate
        }
        return selected?.value
    }
    private fun find(expression: String, chain: MutableSet<String>): Value? {
        checkCancelled()
        if (chain.size >= 16 || !chain.add(expression)) throw IOException("Resource reference cycle or depth limit: $expression")
        val parsed = SdkReferences.tryParseReference(expression)?.reference ?: return null
        return findReference(parsed,chain)
    }
    private fun lookup(reference:Reference,scope:String=namespace):ResourceTable.SearchResult? {
        val id=reference.id
        if(id!=null && id!=0)return framework?.ids?.get(id)
        val name=reference.name
        if(name.pck=="android")return framework?.table?.findResource(name)
        val pck=if(name.pck.isNullOrEmpty())scope else name.pck!!
        if(pck=="android")return framework?.table?.findResource(name.copy(pck=pck))
        if(pck==namespace)return table.findResource(name.copy(pck=pck))
        for(candidate in module.findAllResourceTableForPackage(pck,name.type)){
            val selected=(candidate as? ResourceTable)?.findResource(name.copy(pck=pck));if(selected!=null)return selected
        }
        return null
    }
    private fun findReference(reference:Reference,chain:MutableSet<String>,scope:String=namespace):Value? {
        checkCancelled()
        val found=lookup(reference,scope) ?: return null
        val entry=found.entry
        val value=select(entry) ?: return null
        if(value !is Reference || nullReference(value))return value
        val identity=if(value.id!=null && value.id!=0)"#${value.id}" else reference(value,found.tablePackage.name)
        if(chain.size>=16||!chain.add(identity))throw IOException("Resource reference cycle or depth limit")
        return findReference(value,chain,found.tablePackage.name)
    }
    private fun named(found:ResourceTable.SearchResult):String = "@${found.tablePackage.name}:${found.group.type.tagName}/${found.entry.name}"
    private fun reference(value:Reference,scope:String=namespace):String {
        val id=value.id
        if(id!=null && id!=0) {
            val found=framework?.ids?.get(id) ?: throw IOException("Unknown linked resource ID")
            return (if(value.referenceType==Reference.Type.ATTRIBUTE)"?" else "@")+named(found).removePrefix("@")
        }
        val name=value.name;val pck=if(name.pck.isNullOrEmpty()&&scope!=namespace)scope else name.pck;val prefix=if(pck.isNullOrEmpty())"" else "$pck:"
        if(name.entry.isNullOrEmpty())throw IOException("Missing resource reference identity")
        return "${if(value.referenceType==Reference.Type.ATTRIBUTE)"?" else "@"}$prefix${name.type.tagName}/${name.entry}"
    }
    private fun encode(value: Value,scope:String=namespace): ResourcePlugin.Value? { return when (value) {
        is BasicString -> ResourcePlugin.Value(value.ref.value(),true)
        is StyledString -> ResourcePlugin.Value(value.ref.value(),true)
        is RawString -> ResourcePlugin.Value(value.value.value(),true)
        is Reference -> ResourcePlugin.Value(if(nullReference(value)) "@null" else reference(value,scope),false)
        is BinaryPrimitive -> {
            val item=value.resValue;val data=item.data
            val text=when(item.dataType) {
                DataType.INT_DEC,DataType.INT_HEX -> data.toString()
                DataType.INT_BOOLEAN -> (data != 0).toString()
                DataType.INT_COLOR_ARGB8,DataType.INT_COLOR_RGB8,DataType.INT_COLOR_ARGB4,DataType.INT_COLOR_RGB4 -> String.format(Locale.ROOT,"#%08x",data)
                DataType.FLOAT -> java.lang.Float.intBitsToFloat(data).toString()
                DataType.DIMENSION -> TypedValue.complexToFloat(data).toString() + arrayOf("px","dp","sp","pt","in","mm").getOrNull(data and 15).let { it ?: throw IOException("Invalid dimension unit") }
                DataType.FRACTION -> (TypedValue.complexToFloat(data)*100).toString() + if(data and 15 == 1) "%p" else "%"
                DataType.NULL -> "@null"
                else -> return null
            }
            ResourcePlugin.Value(text,false)
        }
        else -> null
    }
    }
    private data class TableKey(val id: String?, val namespace: String, val source: Boolean)
    private data class Parsed(val table: ResourceTable, val names: Set<String>, val bytes: Int)
    private data class CachedTable(val inputs: Map<String, String>, val parsed: Parsed)
    private data class RegistryState(val modelIdentity: String, val tables: Map<TableKey, CachedTable>)

    /** Scoped version of AndroidIDE's lookup, replace and clear lifecycle. */
    class Registry : ResourcePlugin.TableRegistry {
        private val state = AtomicReference<RegistryState?>(RegistryState("", emptyMap()))

        override fun compile(modelIdentity: String, requested: Configuration, namespace: String,
                             files: Map<String, String>, packages: List<ResourcePlugin.PackageValues>,
                             frameworkTable: File?): ResourcePlugin.ModuleSnapshot {
            if (modelIdentity.isEmpty() || modelIdentity.length > 8192) throw IOException("Invalid resource registry scope")
            val current = state.get() ?: throw IOException("Resource registry is closed")
            val previous = if (current.modelIdentity == modelIdentity) current.tables else emptyMap()
            val next = linkedMapOf<TableKey, CachedTable>()
            var retainedBytes = 0L
            val snapshot = compilePackageTables(requested, namespace, files, packages, frameworkTable) { key, values ->
                checkCancelled()
                val cached = previous[key]?.takeIf { it.inputs == values } ?: run {
                    if (values.size > 32) throw IOException("Values file limit")
                    val inputs = LinkedHashMap(values)
                    CachedTable(inputs, parseSelected(key.namespace, inputs))
                }
                if (retainedBytes + cached.parsed.bytes <= 8L * 1024 * 1024) {
                    retainedBytes += cached.parsed.bytes
                    next[key] = cached
                }
                cached.parsed
            }
            checkCancelled()
            if (!state.compareAndSet(current, RegistryState(modelIdentity, next)))
                throw IOException("Resource registry closed or replaced during preparation")
            return snapshot
        }

        override fun close() { state.set(null) }
    }

    companion object {
        private val SCALARS=setOf(AaptResourceType.STRING,AaptResourceType.INTEGER,AaptResourceType.BOOL,AaptResourceType.COLOR,AaptResourceType.DIMEN,AaptResourceType.FRACTION)
        /** Native archive ordering consumes original parsed references, never an XML-name heuristic. */
        @JvmStatic fun referencedPackages(namespace:String,files:Map<String,String>):Set<String> {
            val parsed=compileSelected(Configuration(),namespace,files,null) as OriginalValues
            val result=linkedSetOf<String>()
            fun visit(value:Value?) {
                checkCancelled()
                when(value) {
                    is Reference -> value.name.pck?.let { if(it.isNotEmpty()&&it!=namespace&&it!="android")result.add(it) }
                    is ArrayResource -> value.elements.forEach{visit(it)}
                    is Style -> {visit(value.parent);value.entries.forEach{visit(it.key);visit(it.value)}}
                    is Plural -> value.values.forEach{visit(it)}
                    is Styleable -> value.entries.forEach{visit(it)}
                    is Macro -> throw IOException("Native package macros are unsupported")
                }
            }
            for(pkg in parsed.table.packages)for(type in AaptResourceType.values()){val group=pkg.findGroup(type)?:continue;for(entry in group.findEntries(null){true})for(value in entry.values)visit(value.value)}
            return Collections.unmodifiableSet(result)
        }
        @JvmStatic fun compile(requested: Configuration, files: Map<String,String>): ResourcePlugin.Snapshot = compileModule(requested,"",files)
        @JvmStatic fun compileModule(requested: Configuration,namespace:String,files:Map<String,String>):ResourcePlugin.ModuleSnapshot = compileSelected(requested,namespace,files,null)
        @JvmStatic fun compileLinked(requested:Configuration,namespace:String,files:Map<String,String>,framework:File):ResourcePlugin.ModuleSnapshot = compileSelected(requested,namespace,files,OriginalLinkedResources.load(requested,framework))
        @JvmStatic fun compilePackages(requested:Configuration,namespace:String,files:Map<String,String>,inputs:List<ResourcePlugin.PackageValues>,framework:File?):ResourcePlugin.ModuleSnapshot =
            compilePackageTables(requested, namespace, files, inputs, framework) { key, values -> parseSelected(key.namespace, values) }

        private fun compilePackageTables(requested: Configuration, namespace: String, files: Map<String, String>,
                                         inputs: List<ResourcePlugin.PackageValues>, framework: File?,
                                         parse: (TableKey, Map<String, String>) -> Parsed): ResourcePlugin.ModuleSnapshot {
            if(inputs.size>32)throw IOException("Resource package table limit")
            val identities=hashSetOf<String>();var bytes=0L
            val packages=inputs.map{input->
                if(!identities.add(input.id)||input.id.isEmpty()||input.id.length>2048||input.namespace.isEmpty()||!ResourcePlugin.Namespace.valid(input.namespace))throw IOException("Invalid resource package table identity")
                for(text in input.files.values){bytes+=text.toByteArray(Charsets.UTF_8).size;if(bytes>8*1024*1024)throw IOException("Resource package table byte limit")}
                val parsed = parse(TableKey(input.id, input.namespace, input.source), input.files)
                if(parsed.table.packages.any{it.name!=input.namespace})throw IOException("Resource package declaration does not match its owner")
                PackageTable(input.id,input.namespace,input.source,parsed.table,parsed.names)
            }
            val linked = framework?.let { OriginalLinkedResources.load(requested, it) }
            val primary = parse(TableKey(null, namespace, true), files)
            if(namespace.isNotEmpty()&&primary.table.packages.any{it.name!=namespace})throw IOException("Primary resource package declaration does not match its owner")
            return OriginalValues(primary.table, OriginalResourceSelector.configuration(requested), primary.names, namespace, linked, packages)
        }

        private fun compileSelected(requested:Configuration,namespace:String,files:Map<String,String>,framework:OriginalLinkedResources?):ResourcePlugin.ModuleSnapshot {
            val parsed = parseSelected(namespace, files)
            return OriginalValues(parsed.table, OriginalResourceSelector.configuration(requested), parsed.names, namespace, framework, emptyList())
        }

        private fun parseSelected(namespace: String, files: Map<String, String>): Parsed {
            if(!ResourcePlugin.Namespace.valid(namespace))throw IOException("Invalid resource namespace")
            if(files.size>32)throw IOException("Values file limit")
            val table=ResourceTable();val names=linkedSetOf<String>();var bytes=0
            val errors=mutableListOf<String>()
            val logger=BlameLogger(object:ILogger {
                override fun error(t: Throwable?,msgFormat: String?,vararg args: Any?) {if(errors.size<8)errors.add(msgFormat ?: "Invalid values XML")}
                override fun warning(msgFormat: String?,vararg args: Any?) {}
                override fun info(msgFormat: String?,vararg args: Any?) {}
                override fun verbose(msgFormat: String?,vararg args: Any?) {}
            })
            try {
                for((path,xml) in files.toSortedMap()) {
                    checkCancelled()
                    if(path.length>256||!path.matches(Regex("values(?:-[A-Za-z0-9_+.-]+)?/[A-Za-z0-9_.-]+\\.xml")))throw IOException("Invalid values snapshot path")
                    val data=xml.toByteArray(Charsets.UTF_8);bytes+=data.size
                    if(data.size>65536||bytes>512*1024)throw IOException("Values byte limit")
                    OriginalLayoutXml().validateSnapshot(xml)
                    inventory(xml,names)
                    val folder=path.substringBefore('/');val config=if(folder=="values")ConfigDescription() else SdkReferences.parseConfiguration(folder.removePrefix("values-"))
                    val factory=SdkXmlFactory.factory()
                    synchronized(factory) {
                        factory.setProperty(XMLInputFactory.SUPPORT_DTD,false)
                        factory.setProperty(XMLInputFactory.IS_SUPPORTING_EXTERNAL_ENTITIES,false)
                        factory.xmlResolver=jaxp.xml.stream.XMLResolver {_,_,_,_->throw IOException("External XML entities are disabled")}
                        object:ByteArrayInputStream(data) {
                            override fun read():Int{checkCancelled();return super.read()}
                            override fun read(b:ByteArray,off:Int,len:Int):Int{checkCancelled();return super.read(b,off,len)}
                        }.use {TableExtractor(table,Source(path),config,TableExtractorOptions(),logger).extract(it)}
                    }
                    if(errors.isNotEmpty())throw IOException("Original values compiler rejected $path")
                }
                checkCancelled()
                table.packages.filter { it.name.isEmpty() }.forEach { it.name=namespace }
                return Parsed(table, names, bytes)
            }catch(cancelled:InterruptedIOException){throw cancelled
            }catch(failure:Exception){checkCancelled();throw IOException("Original values: ${failure.message}",failure)}
        }
        private fun inventory(xml:String,names:MutableSet<String>) {
            val parser=Xml.newPullParser();parser.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES,true);parser.setInput(StringReader(xml))
            while(true){checkCancelled();val event=parser.nextToken();if(event==XmlPullParser.END_DOCUMENT)break;if(event!=XmlPullParser.START_TAG)continue
                if(parser.depth==1&&(parser.name!="resources"||!parser.namespace.isNullOrEmpty()))throw IOException("Values root must be resources")
                if(parser.depth!=2)continue
                val type=when(parser.name){"string-array","integer-array"->"array";"item"->parser.getAttributeValue(null,"type");else->parser.name}
                val name=parser.getAttributeValue(null,"name") ?: continue
                if(type in setOf("string","color","dimen","bool","integer","fraction","array","style"))names.add("@$type/$name")
                if(names.size>512)throw IOException("Values entry limit")
            }
        }
        private fun nullReference(value:Reference):Boolean = value.referenceType == Reference.Type.RESOURCE && value.name == ResourceName.EMPTY && (value.id == null || value.id == 0)
        private fun checkCancelled(){if(Thread.currentThread().isInterrupted)throw InterruptedIOException("Values cancelled")}
    }
}
