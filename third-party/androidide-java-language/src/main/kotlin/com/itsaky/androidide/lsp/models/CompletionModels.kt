package com.itsaky.androidide.lsp.models
// Only the original provider's transport surface. Native Items retain existing RPC/SDK ABI.
typealias CompletionItem = com.termux.ide.java.JavaAnalysis.Item
enum class MatchLevel {NO_MATCH,PREFIX}
class CompletionResult(val items:List<CompletionItem>) {companion object {val EMPTY=CompletionResult(emptyList())}}
