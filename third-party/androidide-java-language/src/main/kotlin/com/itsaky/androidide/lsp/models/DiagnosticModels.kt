package com.itsaky.androidide.lsp.models
import com.itsaky.androidide.models.Range
enum class DiagnosticSeverity {ERROR,WARNING,INFO,HINT}
class DiagnosticItem(var source:String="",var code:String="",var message:String="",var severity:DiagnosticSeverity=DiagnosticSeverity.INFO,var range:Range) {var extra:Any?=null}
class TextEdit(var range:Range,var newText:String)
