package com.termux.ide.designer.widgets

import android.content.Context
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import com.android.aapt.Resources.XmlAttribute
import com.android.aapt.Resources.XmlElement
import com.android.aapt.Resources.XmlNode
import com.itsaky.androidide.inflater.*
import com.itsaky.androidide.inflater.events.*
import com.itsaky.androidide.inflater.internal.*
import com.itsaky.androidide.xml.internal.widgets.util.WidgetParser
import com.itsaky.androidide.xml.widgets.*
import com.termux.ide.plugin.api.LayoutInflaterPlugin
import java.io.*
import java.util.IdentityHashMap
import org.w3c.dom.Element

/** Original recursive inflater with explicit host resource/constructor/parameter callbacks. */
class OriginalLayoutInflater(private val widgets: UpstreamWidgets) : LayoutInflaterPlugin {
    override fun resourcesProtocol():Int = 1
    override fun inflate(context: Context, root: LayoutInflaterPlugin.Node, callbacks: LayoutInflaterPlugin.Callbacks): View {
        try { return inflateSnapshot(context,root,callbacks) }
        catch(failure:IOException){throw failure}
        catch(failure:Exception){throw IOException("Original inflater: ${failure.message}",failure)}
    }
    private fun inflateSnapshot(context: Context, root: LayoutInflaterPlugin.Node, callbacks: LayoutInflaterPlugin.Callbacks): View {
        if (Looper.myLooper() != Looper.getMainLooper()) throw IOException("Inflater requires the UI thread")
        val nodes = ArrayList<LayoutInflaterPlugin.Node>()
        val names = IdentityHashMap<LayoutInflaterPlugin.Node, String>()
        val includes = IdentityHashMap<LayoutInflaterPlugin.Node, String>()
        val references = LinkedHashMap<String,File>()
        val documents = LinkedHashMap<File,LayoutInflaterPlugin.Node>()
        val rootFile = File(root.sourcePath);documents[rootFile] = root
        val seen = java.util.Collections.newSetFromMap(IdentityHashMap<LayoutInflaterPlugin.Node,Boolean>())
        var viewCount=0
        fun collect(node: LayoutInflaterPlugin.Node, depth: Int, includeDepth: Int) {
            cancelled()
            if (depth > 48 || includeDepth > 8 || !seen.add(node) || nodes.size >= 768 || node.element.attributes.length > 128) throw IOException("Inflater snapshot structure limit")
            nodes.add(node)
            val tag = node.element.tagName
            when(node.kind){
                LayoutInflaterPlugin.Node.VIEW -> {
                    if(++viewCount>256)throw IOException("Inflater view limit")
                    names[node]=if(tag=="include"||tag=="merge")"com.termux.ide.preview.Unresolved$tag" else tag
                }
                LayoutInflaterPlugin.Node.INCLUDE -> {
                    if(tag!="include" || node.element.namespaceURI?.isNotEmpty()==true || node.children.size!=1 || documents.size>=257)throw IOException("Invalid include snapshot")
                    names[node]="include"
                    val alias="@layout/__termux_preview_include_${includes.size+1}"
                    val file=File("__termux_preview_include_${includes.size+1}.xml")
                    includes[node]=alias;references[alias]=file;documents[file]=node.children.single()
                }
                LayoutInflaterPlugin.Node.MERGE -> {
                    if(tag!="merge" || node.element.namespaceURI?.isNotEmpty()==true)throw IOException("Invalid merge snapshot")
                    names[node]="merge"
                }
                else -> throw IOException("Invalid snapshot node kind")
            }
            for (child in node.children) collect(child,depth+1,includeDepth+if(node.kind==LayoutInflaterPlugin.Node.INCLUDE)1 else 0)
        }
        collect(root,0,0)
        val bindings = IdentityHashMap<XmlElement,LayoutInflaterPlugin.Node>()
        val processors = LinkedHashMap<File,com.android.aaptcompiler.XmlProcessor>()
        var totalBytes=0
        for((file,documentRoot) in documents){
            cancelled()
            val sourceNodes=ArrayList<LayoutInflaterPlugin.Node>()
            val text=StringWriter();val serializer=android.util.Xml.newSerializer();serializer.setOutput(text)
            fun write(node:LayoutInflaterPlugin.Node){
                cancelled();sourceNodes.add(node)
                val element=node.element;val attrs=element.attributes;val uri=element.namespaceURI ?: ""
                if(uri.isNotEmpty())serializer.setPrefix(element.prefix ?: "",uri)
                for(i in 0 until attrs.length){
                    val attr=attrs.item(i);val attrUri=attr.namespaceURI ?: ""
                    if(attrUri=="http://www.w3.org/2000/xmlns/")serializer.setPrefix(if(attr.nodeName=="xmlns")"" else attr.localName,attr.nodeValue)
                    else if(attrUri.isNotEmpty() && attrUri!="http://www.w3.org/XML/1998/namespace")serializer.setPrefix(attr.prefix ?: "",attrUri)
                }
                val tag=names[node]!!.substringAfter(':');serializer.startTag(uri,tag)
                for(i in 0 until attrs.length){
                    val attr=attrs.item(i);if(attr.namespaceURI=="http://www.w3.org/2000/xmlns/" || node.kind==LayoutInflaterPlugin.Node.INCLUDE && attr.nodeName=="layout" && attr.namespaceURI.isNullOrEmpty())continue
                    serializer.attribute(attr.namespaceURI ?: "",attr.localName ?: attr.nodeName,attr.nodeValue)
                }
                if(node.kind==LayoutInflaterPlugin.Node.INCLUDE)serializer.attribute("","layout",includes[node]!!)
                else for(child in node.children)write(child)
                serializer.endTag(uri,tag)
            }
            write(documentRoot);serializer.flush();val xml=text.toString()
            totalBytes+=xml.toByteArray(Charsets.UTF_8).size;if(totalBytes>2*1024*1024)throw IOException("Inflater resource byte limit")
            val processor=OriginalLayoutXml().process(documentRoot.sourcePath,xml)
            if(processor.xmlResources.size!=1)throw IOException("Inflater resource snapshot must contain one resource")
            var index=0
            fun bind(node:XmlNode){
                if(node.nodeCase!=XmlNode.NodeCase.ELEMENT || index>=sourceNodes.size)throw IOException("Expanded XML node mismatch")
                val source=sourceNodes[index++];if(node.element.name!=names[source]?.substringAfter(':'))throw IOException("Expanded XML identity mismatch")
                bindings[node.element]=source;for(child in node.element.childList)bind(child)
            }
            bind(processor.xmlResources.single().xmlProto);if(index!=sourceNodes.size)throw IOException("Expanded XML node count mismatch")
            processors[file]=processor
        }
        val registry=LinkedHashMap<String,Widget>()
        for(node in nodes)if(node.kind==LayoutInflaterPlugin.Node.VIEW && node.platform){
            val short=node.element.tagName.substringAfterLast('.')
            val name=when(short){"View","SurfaceView","TextureView" -> "android.view.$short";"WebView" -> "android.webkit.WebView";"GestureOverlayView" -> "android.gesture.GestureOverlayView";else -> "android.widget.$short"}
            val type=Class.forName(name,false,View::class.java.classLoader)
            if(type.classLoader!=View::class.java.classLoader || !View::class.java.isAssignableFrom(type))throw IOException("Non-platform widget in snapshot")
            val kind=if(ViewGroup::class.java.isAssignableFrom(type))'L' else 'W'
            registry[name]=WidgetParser.parse("$kind$name android.view.View") ?: throw IOException("Invalid SDK widget metadata")
        }
        val table=object:WidgetTable{
            override fun getWidget(name:String):Widget?=registry[name]
            override fun findWidgetWithSimpleName(name:String):Widget?=registry.values.firstOrNull{it.simpleName==name}
            override fun getAllWidgets():Set<Widget> = registry.values.toSet()
        }
        val parent=FrameLayout(context)
        parent.layoutDirection=context.resources.configuration.layoutDirection
        val session=Session(widgets,callbacks,bindings)
        var succeeded=false;var primaryFailure:Throwable?=null
        try {
            session.module=SnapshotModule(processors,references,table)
            val inflated=session.inflate(rootFile,parent)
            if(inflated.size!=1)throw IOException("Expected one expanded preview root")
            val result=inflated.single();result.parent?.removeChild(result)
            succeeded=true
            return result.view
        } catch(failure:IOException){primaryFailure=failure;throw failure
        } catch(failure:Exception){val wrapped=IOException("Original inflater: ${failure.message}",failure);primaryFailure=wrapped;throw wrapped
        } catch(failure:LinkageError){primaryFailure=failure;throw failure
        } finally {
            session.close()
            if(!succeeded){val cleanup=session.releaseCreated();if(cleanup!=null){if(primaryFailure!=null)primaryFailure.addSuppressed(cleanup)else throw cleanup}}
        }
    }

    private class Rejected : RuntimeException()
    private class Session(val widgets:UpstreamWidgets,val callbacks:LayoutInflaterPlugin.Callbacks,val bindings:IdentityHashMap<XmlElement,LayoutInflaterPlugin.Node>) : LayoutInflaterImpl() {
        private var current:LayoutInflaterPlugin.Node?=null
        private val byView=IdentityHashMap<View,LayoutInflaterPlugin.Node>()
        private val created=ArrayList<View>()
        init {
            inflationEventListener=object:IInflateEventsListener{
                override fun onEvent(event:IInflationEvent<*>) {
                    if(event is OnInflateViewEvent){val model=event.data;byView[model.view]?.let{callbacks.finish(it,model.view)}}
                }
            }
        }
        override fun onCreateView(element:XmlElement,parent:IViewGroup,module:SnapshotModule,widgets:WidgetTable):List<IView> {
            cancelled();val old=current;current=bindings[element] ?: throw IOException("Unknown inflater node")
            try{return super.onCreateView(element,parent,module,widgets)}catch(rejected:Rejected){return emptyList()}finally{current=old}
        }
        private fun create(parent:ViewGroup):IView {
            val node=current ?: throw IOException("Missing inflater source")
            val view=callbacks.create(node,parent)
            if(view.parent!=null)throw IOException("Inflater callback returned an attached view")
            created.add(view);byView[view]=node
            if(callbacks is LayoutInflaterPlugin.NativeDefaults && callbacks.nativeDefaults(node))
                widgets.bindNativeModel(view,node.sourcePath,node.resourceName,node.element)
            else widgets.bindModel(view,node.sourcePath,node.resourceName,node.element)
            return widgets.boundModel(view) ?: throw IOException("Original model binding failed")
        }
        override fun onCreatePlatformView(widget:Widget,parent:ViewGroup,module:SnapshotModule,widgets:WidgetTable):IView=create(parent)
        override fun onCreateUnsupportedView(name:String,isLayout:Boolean,message:String,parent:ViewGroup):IView=create(parent)
        override fun applyAttributes(element:XmlElement,view:ViewImpl,parent:IViewGroup,attachToParent:Boolean,shouldApplyAttr:(XmlAttribute)->Boolean) {
            if(!attachToParent){
                // Original include replacement has already attached the embedded view.
                // Effective properties/params were prepared by the selected resource facade;
                // preserve those SDK results while retaining the original IncludeView metadata.
                val source=bindings[element] ?: throw IOException("Missing include source")
                val attrs=source.element.attributes
                for(i in 0 until attrs.length){
                    val attr=attrs.item(i);val uri=attr.namespaceURI
                    if(uri=="http://www.w3.org/2000/xmlns/")continue
                    val namespace=if(uri.isNullOrEmpty())null else NamespaceImpl(attr.prefix ?: "",uri)
                    view.addAttribute(componentFactory.createAttr(view,namespace,attr.localName ?: attr.nodeName,attr.nodeValue),false,true)
                }
                return
            }
            val node=byView[view.view] ?: throw IOException("Missing view source")
            callbacks.prepare(node,view.view)
            val params=callbacks.parameters(byView[parent.view],parent.view as ViewGroup,node,view.view)
            if(params==null){
                widgets.release(view.view);callbacks.discarded(node,view.view);created.remove(view.view);byView.remove(view.view);throw Rejected()
            }
            view.view.layoutParams=params
            if(attachToParent)parent.addChild(view)
        }
        fun releaseCreated():RuntimeException? {
            var failure:RuntimeException?=null
            for(view in created)try{widgets.release(view)}catch(error:RuntimeException){if(failure==null)failure=error else failure.addSuppressed(error)}
            created.clear();byView.clear();return failure
        }
    }
    companion object {private fun cancelled(){if(Thread.currentThread().isInterrupted)throw InterruptedIOException("Inflater cancelled")}}
}
