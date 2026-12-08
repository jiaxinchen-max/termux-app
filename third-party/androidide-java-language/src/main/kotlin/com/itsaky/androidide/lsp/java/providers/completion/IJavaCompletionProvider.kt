package com.itsaky.androidide.lsp.java.providers.completion
import com.itsaky.androidide.lsp.java.compiler.*
import com.itsaky.androidide.lsp.models.*
import com.itsaky.androidide.lsp.api.IServerSettings
import jdkx.lang.model.element.*
import openjdk.source.util.TreePath
import java.nio.file.Path
/** Native prefix/Item facade; the original member-reference selector is compiled separately. */
abstract class IJavaCompletionProvider(cursor:Long,file:Path,compiler:JavaCompilerService,settings:IServerSettings) {
 private val native=compiler.context
 abstract fun doComplete(task:CompileTask,path:TreePath,partial:String,endsWithParen:Boolean):CompletionResult
 protected fun abortCompletionIfCancelled(){com.itsaky.androidide.progress.ProgressManager.Companion.abortIfCancelled()}
 protected fun matchLevel(name:CharSequence,partial:CharSequence):MatchLevel=if(name.toString().startsWith(partial.toString()))MatchLevel.PREFIX else MatchLevel.NO_MATCH
 protected fun putMethod(method:ExecutableElement,groups:MutableMap<String,MutableList<ExecutableElement>>){groups.getOrPut(method.simpleName.toString()){mutableListOf()}.add(method)}
 protected fun keyword(name:String,partial:CharSequence,score:Int):CompletionItem=native.keyword(name)
 protected fun item(task:CompileTask,element:Element,match:MatchLevel):CompletionItem=native.item(element)
 protected fun method(task:CompileTask,methods:List<ExecutableElement>,overload:Boolean,match:MatchLevel,partial:String):CompletionItem=native.methods(methods)
}
