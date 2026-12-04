"""Explicit compile-copy adaptations of the pinned AndroidIDE adapter runtime."""
import re
import importlib.util
import pathlib
_PARSER_PATH = pathlib.Path(__file__).with_name('adapt-parser-plugin.py')
_parser_spec = importlib.util.spec_from_file_location('parser_adapt', _PARSER_PATH)
_parser = importlib.util.module_from_spec(_parser_spec)
_parser_spec.loader.exec_module(_parser)



def adapt_widget(name, text):
    parsed = _parser.adapt_parser(name, text)
    if parsed is not None: return parsed
    if name.endswith('/UiWidget.kt'):
        text = re.sub(r'^import (?:androidx.annotation.*|com.blankj.utilcode.util.SizeUtils|com.itsaky.androidide.inflater.utils.lookupComponentFactory)\n', '', text, flags=re.M)
        text = text.replace('ViewFactory.createViewInstance(', 'com.termux.ide.designer.widgets.SnapshotViewFactory.createViewInstance(')
        text = text.replace('androidx.core.view.updatePaddingRelative', 'com.termux.ide.designer.widgets.updatePaddingRelative')
        text = text.replace('com.itsaky.androidide.inflater.internal.utils.ViewFactory', 'com.termux.ide.designer.widgets.SnapshotViewFactory')
        text = text.replace('@StringRes ', '').replace('@DrawableRes ', '').replace('label: Int', 'label: String').replace('icon: Int', 'icon: String')
        text = text.replace('SizeUtils.dp2px(8f)', 'kotlin.math.round(8f * context.resources.displayMetrics.density).toInt()')
        start = text.index('  private fun createView(layoutFile: LayoutFile, v: View) =')
        end = text.index('  override fun equals', start)
        text = text[:start] + """  private fun createView(layoutFile: LayoutFile, v: View): IView {
    val model = com.itsaky.androidide.inflater.DefaultComponentFactory().createView(layoutFile, name, v) as ViewImpl
    val adapter = com.termux.ide.designer.widgets.UpstreamWidgets.adapterFor(v)
    adapter.values = com.termux.ide.designer.widgets.PreviewModelTree.NO_VALUES
    model.previewAdapter = adapter
    return model
  }

""" + text[end:]
        text = text.replace('    (view as? IViewGroup)?.apply {', '    try {\n    (view as? IViewGroup)?.apply {').replace('    return view\n  }', '    return view\n    } catch (error: Throwable) {\n      com.termux.ide.designer.widgets.UpstreamWidgets.releaseTree(v)\n      throw error\n    }\n  }')
        return text.replace('result + label', 'result + label.hashCode()').replace('result + icon', 'result + icon.hashCode()')
    if name.endswith('/WidgetTable.kt'):
        text = text.replace('import com.itsaky.androidide.lookup.Lookup\n', '')
        return re.sub(r'  companion object \{[\s\S]*?^  \}\n', '', text, flags=re.M)
    if name.endswith('/IDTable.kt'):
        return text.replace('internal object IDTable', 'class IDTable')
    if name.endswith('/ILayoutInflater.kt'):
        text = text.replace('import com.itsaky.androidide.lookup.Lookup.Key\n', '').replace('import com.itsaky.androidide.projects.android.AndroidModule', 'import com.termux.ide.designer.widgets.SnapshotModule as AndroidModule')
        return re.sub(r'    @JvmField val LOOKUP_KEY = Key<ILayoutInflater>\(\)\n', '', text)
    if name.endswith('/LayoutInflaterImpl.kt'):
        for value in ['import com.android.SdkConstants.EXT_XML', 'import com.itsaky.androidide.inflater.IComponentFactory.Companion.LAYOUT_INFLATER_COMPONENT_FACTORY_KEY', 'import com.itsaky.androidide.inflater.internal.utils.parseLayoutReference', 'import com.itsaky.androidide.inflater.utils.endParse', 'import com.itsaky.androidide.inflater.utils.isParsing', 'import com.itsaky.androidide.inflater.utils.startParse', 'import com.itsaky.androidide.lookup.Lookup']:
            text = text.replace(value + '\n', '')
        text = text.replace('import com.itsaky.androidide.projects.android.AndroidModule', 'import com.termux.ide.designer.widgets.SnapshotModule as AndroidModule')
        text = text.replace('com.itsaky.androidide.inflater.internal.utils.ViewFactory', 'com.termux.ide.designer.widgets.SnapshotViewFactory')
        text = text.replace('  private var manuallyStartedParse = false', '  private val previewIds = IDTable()').replace('IDTable.', 'previewIds.')
        text = text.replace('    set(value) {\n      field = value\n      Lookup.getDefault().update(LAYOUT_INFLATER_COMPONENT_FACTORY_KEY, value)\n    }', '')
        text = text.replace('    if (manuallyStartedParse) {\n      // end the pare only if we called startParse()\n      endParse()\n    }', '    previewIds.newRound()')
        text = text.replace('val file = parseLayoutReference(layout.value)', 'val file = module?.resolveLayout(layout.value)').replace('!file.exists() || !file.isFile || file.extension != EXT_XML', 'module?.contains(file) != true || file.extension != "xml"')
        text = text.replace('return com.itsaky.androidide.inflater.utils.processXmlFile(file, LAYOUT)', 'return (module ?: throw InflateException("Missing selected snapshot module")).let { it.processXmlFile(file) to it }')
        text = text.replace('  private fun onCreateUnsupportedView(', '  protected open fun onCreateUnsupportedView(')
        start = text.index('    return if (isLayout) {', text.index('  protected open fun onCreateUnsupportedView('))
        end = text.index('\n  }', start)
        text = text[:start] + '    throw InflateException(message)' + text[end:]
        start = text.index('    if (!isParsing) {', text.index('  private fun startInflation('));end = text.index('    inflationEventListener?.onEvent(InflationStartEvent())', start)
        text = text[:start] + '    requireNotNull(module) { "Missing selected snapshot module" }\n' + text[end:]
        text = text.replace('LayoutFile(this.primaryInflatingFile, file.name.entry!!)', 'LayoutFile(java.io.File(file.source.path), file.name.entry!!)')
        text = text.replace('if (inflated.isEmpty() || inflated.size > 1)', 'if (processor.xmlResources.any { it.file == processor.primaryFile && it.xmlProto.element.name == "merge" } || inflated.isEmpty() || inflated.size > 1)')
        return text
    if name.endswith('/ViewGroupImpl.kt'):
        return text.replace('  internal var childrenModifiable = true', '  internal var childrenModifiable = true\n  var nativeChildOffset = 0').replace('this.view.addView(view.view, idx)', 'this.view.addView(view.view, nativeChildOffset + idx)')
    if name.endswith('/DesignerTextureView.kt'):
        return text.replace('import androidx.annotation.StyleRes\n', '').replace('@StyleRes ', '')
    if name.endswith('/viewParseUtils.kt'):
        return text.replace('fun parseId(resName: String, value: String, def: Int = 0)', 'fun parseId(ids: IDTable, resName: String, value: String, def: Int = 0)').replace('?.third ?: return 0', '?.third ?: return def').replace('return IDTable.get(resName, name)', 'return ids.get(resName, name)')
    if name.endswith('/IncludeView.kt'):
        return text.replace('override fun removeFromParent() = embedded.removeFromParent()', 'override fun removeFromParent() { parent?.removeChild(this) }')
    if name.endswith('/AttributeHandlerScope.kt'):
        return text
    if name.endswith('/INamespace.kt'):
        return text.replace('import com.android.SdkConstants.ANDROID_NS_NAME\n', '').replace('import com.android.SdkConstants.ANDROID_URI\n', '').replace('NamespaceImpl(ANDROID_NS_NAME, ANDROID_URI)', 'NamespaceImpl("android", "http://schemas.android.com/apk/res/android")')
    if name.endswith('/NamespaceImpl.kt'):
        return text.replace('import android.os.Parcelable\n', '').replace('import kotlinx.parcelize.Parcelize\n', '').replace('@Parcelize\n', '').replace(': INamespace, Parcelable', ': INamespace')
    if name.endswith('/ViewUtils.kt'):
        return text.replace('import com.android.SdkConstants.ANDROID_PKG\n', '').replace('ANDROID_PKG == split[0]', '"android" == split[0]')
    if name.endswith('/IComponentFactory.kt'):
        text = text.replace('import com.itsaky.androidide.lookup.Lookup.Key\n', '')
        return text[:text.index('  companion object {')] + '}\n'
    if name.endswith('/DefaultComponentFactory.kt'):
        return text.replace('    return if (view is ViewGroup) {\n      ViewGroupImpl(file, name, view)\n    } else ViewImpl(file, name, view)', '    return (if (view is ViewGroup) {\n      ViewGroupImpl(file, name, view)\n    } else ViewImpl(file, name, view)).also { it.previewFactory = this }')
    if name.endswith('/inflaterUtils.kt'):
        header = text[:text.index('import com.android.aaptcompiler.AaptResourceType')]
        begin = text.index('@JvmOverloads\nfun newAttribute(')
        end = text.index('/**\n * Processes the XML file', begin)
        body = text[begin:end].replace('lookupComponentFactory()', '(view as? ViewImpl)?.previewFactory')
        return header + 'import com.itsaky.androidide.inflater.*\nimport com.itsaky.androidide.inflater.internal.AttributeImpl\nimport com.itsaky.androidide.inflater.internal.ViewImpl\n\n' + body
    if name.endswith('/ViewImpl.kt'):
        text = text.replace('import androidx.core.content.ContextCompat.getDrawable\n', '').replace('import com.itsaky.androidide.resources.R.drawable\n', '').replace('import org.slf4j.LoggerFactory\n', '')
        text = re.sub(r'  companion object \{[\s\S]*?^  \}\n', '', text, flags=re.M)
        text = re.sub(r'^      log\.warn[^\n]*\n', '', text, flags=re.M)
        text = text.replace('getDrawable(view.context, drawable.bg_designer_view)', 'com.termux.ide.designer.widgets.UpstreamWidgets.highlight(view.context)')
        text = text.replace('  private var fg: Drawable? = null', '  var previewAdapter: com.itsaky.androidide.inflater.IViewAdapter<*>? = null\n  var previewFactory: com.itsaky.androidide.inflater.IComponentFactory? = null\n  var lastAttributeApplied: Boolean = false\n    private set\n\n  private var fg: Drawable? = null')
        return text.replace('    adapter.apply(this, attribute)', '    lastAttributeApplied = adapter.apply(this, attribute)')
    if name.endswith('/IViewAdapter.kt'):
        text = text.replace('import com.android.SdkConstants\n', '').replace(' : AbstractParser()', ' : com.termux.ide.designer.widgets.AdapterValues()')
        text = text.replace('SdkConstants.ANDROID_URI', 'INamespace.ANDROID.uri')
        at = text.index('  /** The attributes that are supported by the adapter.')
        text = text[:at] + '  fun supportedNames(): Array<String> = attributeHandlers.keys.toTypedArray()\n  fun applyDirect(view: T, name: String, value: String): Boolean {\n    if (view.layoutParams == null) view.layoutParams = android.view.ViewGroup.LayoutParams(-2, -2)\n    val file = com.itsaky.androidide.inflater.internal.LayoutFile(java.io.File("preview"), "preview")\n    val model = DefaultComponentFactory().createView(file, view.javaClass.name, view) as ViewImpl\n    model.previewAdapter = this\n    model.addAttribute(AttributeImpl(INamespace.ANDROID, name, value))\n    return model.lastAttributeApplied\n  }\n\n' + text[at:]
        return text
    if any(name.endswith('/' + n) for n in ['IAttribute.kt', 'IView.kt', 'IViewGroup.kt', 'IViewGroupAdapter.kt', 'ForwardingViewGroup.kt', 'LayoutStrategy.kt', 'AttributeImpl.kt', 'LayoutFile.kt', 'ViewGroupImpl.kt', 'ImmutableAttributeImpl.kt', 'ImmutableViewImpl.kt', 'ImmutableViewGroupImpl.kt', 'ForwardingView.kt', 'IncludeView.kt']):
        return text
    if '/internal/adapters/' not in name:
        return None
    text = re.sub(r'^import (?:androidx\.annotation\..*|com\.itsaky\.androidide\.(?:annotations\..*|resources\..*))\n', '', text, flags=re.M)
    text = re.sub(r'\b(?:R\.)?(?:string|drawable)\.(\w+)', lambda m: '"' + m.group(1) + '"', text)
    text = text.replace('@StringRes ', '').replace('@DrawableRes ', '').replace('title: Int', 'title: String').replace('icon: Int', 'icon: String')
    text = text.replace('(view.view as ImageView).setImageResource("ic_android")', '(view.view as ImageView).setImageDrawable(com.termux.ide.designer.widgets.UpstreamWidgets.androidIcon())')
    text = re.sub(r'^@(?:ViewAdapter|IncludeInDesigner|com\.itsaky\.androidide\.annotations\.inflater\.ViewAdapter)\([\s\S]*?\)\n', '', text, flags=re.M)
    text = re.sub(r'^  @ChecksSdkIntAtLeast[^\n]*\n', '', text, flags=re.M)
    text = text.replace('create("minHeight") { view.minimumWidth', 'create("minHeight") { view.minimumHeight')
    text = text.replace('create("minWidth") { view.minimumHeight', 'create("minWidth") { view.minimumWidth')
    for attribute, setter in [('translationX', 'translationX'), ('translationY', 'translationY'),
                              ('translationZ', 'translationZ'), ('transformPivotX', 'pivotX'),
                              ('transformPivotY', 'pivotY')]:
        text = text.replace('create("' + attribute + '") { view.' + setter + ' = parseFloat(value) }',
                            'create("' + attribute + '") { view.' + setter + ' = parseDimensionF(context, value) }')
    text = text.replace('"fillViewPort"', '"fillViewport"')
    if name.endswith('/AdapterViewAdapter.kt'):
        text = text.replace('  protected open fun newSimpleAdapter(ctx: Context): ArrayAdapter<String> {',
                            '  fun previewAdapter(ctx: Context): ArrayAdapter<String> = newSimpleAdapter(ctx)\n\n  protected open fun newSimpleAdapter(ctx: Context): ArrayAdapter<String> {')
    if name.endswith('/SpinnerAdapter.kt'):
        text = text.replace('view.dropDownWidth = parseDimension(context, value, 0)', 'view.dropDownWidth = parsePopupDimension(context, value)')
    if name.endswith('/ListViewAdapter.kt'):
        text = text.replace('import com.blankj.utilcode.util.SizeUtils\n', '')
        text = text.replace('SizeUtils.dp2px(1f)', 'Math.round(context.resources.displayMetrics.density)')
    if name.endswith('/AnalogClockAdapter.kt'):
        text = text.replace('@RequiresApi(VERSION_CODES.S)\n', '')
    if name.endswith('/GestureOverlayViewAdapter.kt'):
        text = text.replace('import com.blankj.utilcode.util.ReflectUtils\n', '')
        before = '    create("fadeDuration") {\n      ReflectUtils.reflect(view).field("mFadeDuration", parseLong(value, 150))\n    }\n'
        assert text.count(before) == 1
        text = text.replace(before, '')
    if name.endswith('/ChronometerAdapter.kt'):
        text = text.replace('create("format") { view.format = parseString(value) }', 'create("format") { view.format = parseString(value); view.base = view.base }')
    if name.endswith('/AutoCompleteTextViewAdapter.kt'):
        text = text.replace('view.dropDownWidth = parseDimension(context, value)', 'view.dropDownWidth = parsePopupDimension(context, value)')
        text = text.replace('view.dropDownHeight = parseDimension(context, value)', 'view.dropDownHeight = parsePopupDimension(context, value)')
    if name.endswith('/TextViewAdapter.kt'):
        # The original TextView handlers use absolute setters for Start/End and leave
        # drawable bounds to callers. SDK XML uses intrinsic bounds and relative slots.
        relative = 'val drawablesRelative = view.compoundDrawablesRelative\n      view.setCompoundDrawables('
        assert text.count(relative) == 2
        text = text.replace(relative, 'val drawablesRelative = view.compoundDrawablesRelative\n      view.setCompoundDrawablesRelativeWithIntrinsicBounds(')
        assert text.count('view.setCompoundDrawables(') == 4
        text = text.replace('view.setCompoundDrawables(', 'view.setCompoundDrawablesWithIntrinsicBounds(')
        text = text.replace('create("autoLink") { view.autoLinkMask = parseAutoLinkMask(value) }',
                            'create("autoLink") { view.autoLinkMask = parseAutoLinkMask(value); view.text = view.text }')
        text = text.replace('view.marqueeRepeatLimit = parseInteger(value, Int.MAX_VALUE)',
                            'view.marqueeRepeatLimit = if (value == "marquee_forever") -1 else parseInteger(value, 3)')
        text = text.replace('import com.blankj.utilcode.util.SizeUtils\n', '')
        text = text.replace('SizeUtils.sp2px(14f).toFloat()', '14f * context.resources.displayMetrics.scaledDensity')
        text = text.replace('create("lineHeight") { view.setLines(parseInteger(value, Int.MAX_VALUE)) }',
                            'create("lines") { view.setLines(parseInteger(value, 1)) }\n    create("lineHeight") { if (android.os.Build.VERSION.SDK_INT >= 28) view.setLineHeight(parseDimension(context, value)) else throw UnsupportedOperationException("lineHeight requires Android 9+") }')
        # Android exposes the web flag under the XML name web, not a Java enum alias.
    if name.endswith('/ToggleButtonAdapter.kt'):
        text = text.replace('import com.blankj.utilcode.util.ReflectUtils.reflect\n', '')
        text = text.replace('    create("disabledAlpha") { reflect(view).field("mDisabledAlpha", parseFloat(value, 0.5f)) }\n', '')
    text = text.replace('view.layoutTransition = LayoutTransition()', 'view.layoutTransition = if (parseBoolean(value)) LayoutTransition() else null')
    text = text.replace('import androidx.core.view.updatePadding', 'import com.termux.ide.designer.widgets.updatePadding')
    return text
