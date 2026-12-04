# 设计器按需绘图与控件插件 v12

v12在系统预览中接通PNG/JPEG/静态WebP和九宫格原始图片及mipmap资源。原AGP合并器v3保留选中字节和限定符；插件新增兼容的compileSnapshot ABI，XML仍为字符串，图片为只有base64字段的对象，不读项目路径。旧compile XML入口保留。

图片不转码，SDK BitmapFactory.inJustDecodeBounds核对MIME、宽高不超过2048及总像素8Mi；API28+用ImageDecoder公开头回调在分配像素前拒绝动画。API26/27明确不支持WebP预览。每图片不超过1MiB，整个编译快照6MiB、256文件，XML仍64KiB/文件及2MiB总量。设备AAPT2处理PNG/九宫格及资源表，系统Resources/DrawableInflater负责密度、位图、tile/scale和绘制；不增加图片解码器或合并器，不运行项目代码。原可编辑近似预览尚未解析图片，引用时继续给出提示。


v11另提供独立的只读“系统预览”：私有XML快照经设备Termux原生AAPT2 compile/link为无DEX、hasCode=false的资源APK；公开PackageManager资源加载API、独立Resources/Theme和系统LayoutInflater负责资源解析与控件构造。Android系统实现由设备提供，未复制或另写资源表/控件inflater。宿主只保留稳定ABI、快照/任务与界面；SDK编译/加载桥在本按需DEX里。

只接受有界values/layout/drawable/color XML；多源集沿用已公开AGP合并器v1，目前该路径不收集color目录。AAPT未解析的依赖/二进制资源、字体和框架库样式会明确失败，不回退成错误的近似图。当前草稿作为保留名的独立根布局编译，引用仍用所选资源配置；资源APK不安装，不写回项目。SDK34为编译平台，仍需后续更多API兼容验证。

系统预览仅构造固定SDK View白名单，BootClassLoader不包含项目/宿主类；在构造前拒绝fragment/view class、onClick/inputMethod（含style）、资源动画入口、循环/动态include及超限XML，限制展开节点和网格/评分数值。禁用焦点/状态保存/交互，取消中断并回收直接AAPT2进程，关闭/重建删除该次快照与APK。原可编辑预览及历史继续独立保留；不宣称AndroidIDE原inflater主循环/元数据或自定义View已完成。

固定 AndroidIDE `77ee1a315f34b9ed74a9da94f94a0dc276f72ff6` 的 11 个 VectorMaster Java 文件及 30 个 drawable/adapter/runtime Kotlin 文件，真实编译为独立 DEX JAR，原字节和许可记录在 upstream-lock.json。实现不进入主 APK。v6 的原属性分发使用 Kotlin 标准库，固定 stdlib 1.9.24 随外部插件交付，其源码及许可在 dependencies/。v2/v3 已公开交付，旧载荷/源码保留。

v3 在已有 vector/shape 子集上接入原 StateListParser、LayerListParser、InsetDrawableParser。v4另外支持selector/layer-list的item及inset内联shape、vector或其他受支持组合。渲染副本将内联孩子赋予本次解析私有名称，继续交给相同原解析器组装；原项目XML不展开写回。组合子绘图也可通过 android:drawable 引用默认 drawable XML 或颜色；宿主按控件自身主题准备只读可达资源图，插件每次解析创建独立 Drawable。支持状态顺序/正负状态、层叠与四边像素 inset。层叠与 inset 的尺寸按 Android XML 像素偏移截断，保留上游原生 Drawable 组装算法。

资源图最多32文件/512KiB、每份64KiB、引用深度8；插件最多64次展开，拒绝循环/未知属性/未解析引用。层ID/重力/宽高、相对/百分比/负 inset、constantSize/variablePadding/淡入淡出、其他绘图类型和限定符/依赖/框架资源暂不支持，明确拒绝。

```sh
python3 tools/ide/build-drawable-plugin.py --java-home "$JAVA_HOME"
```

使用本地 Android SDK34/build-tools34及已固定摘要的 Kotlin1.9.24工具缓存；属于 SDK/ART 插件任务。构建适配副本去掉独立框架/日志依赖，显式SDK标量/引用桥接；状态字符串判断用Java桥接避免引入Kotlin运行时。javap检查7份drawable Kotlin类无Kotlin运行时代码调用；adapter runtime 使用已固定的 stdlib。源码 ZIP 包含原始文件、适配器、共享ABI和复现脚本，不含工具链。载荷安装仍使用宿主已有尺寸/SHA/协议校验与只读代码缓存。

v4修正上游VectorMaster在非正方形Drawable边界内居中等比缩放的偏差：填充路径采用Android原生viewport到双轴bounds缩放；原描边模型改用viewport单位，但非等比/组变换描边的完整原生一致性仍未验收。原始文件保持字节不变，仅适配编译副本。


v5另外编译原ClipDrawableParser与ScaleDrawableParser（共18份上游源、7份Kotlin），支持引用/内联孩子、水平/垂直/双向clip、SDK gravity flags与0%–100% scale。原layer-list编译副本补标准Android background/progress/secondaryProgress层ID与nest/stack paddingMode。SDK枚举/百分比转换留在显式标量桥接，绘制与级别变化由Android ClipDrawable/ScaleDrawable/LayerDrawable完成，不增加绘图算法或Kotlin runtime。

宿主使用Android原生ProgressBar/SeekBar，薄适配范围/主次进度/确定与不定模式/绘图引用、字面颜色tint及常见PorterDuff mode、尺寸、thumb/tickMark/offset/splitTrack，保留SDK样式逻辑padding。支持有限公开@android:style/Widget(.Material).ProgressBar/SeekBar命名样式及本地继承；通用框架样式/主题与AppCompat/Material控件仍未接入。非零min要求API26+，公开min/max尺寸setter要求API29+。其余ID、自定义级别绘图、scale useIntrinsicSizeAsMinimum、状态色和更广平台兼容仍待扩展。


v6 真正编译原 IViewAdapter 的 handler 注册/分发、AttributeHandlerScope、View/ViewGroup/LinearLayout/FrameLayout/RelativeLayout/ScrollView/HorizontalScrollView/GridLayout 共 8 个 adapter，及原视图枚举解析。宿主 ABI 只传 SDK View、字面值和尺寸/重力回调，插件不保留 Activity/View；KSP 注册表改为固定 SDK 注册表，去掉设计器元数据、原项目 ViewImpl 包装和资源图标依赖。编译副本修正 minWidth/minHeight 对调、fillViewport 拼写、动画 false 分支、translation/pivot 尺寸单位。

接入通用视图的透明度/变换/尺寸/方向/裁剪，布局容器的裁剪/焦点/测量/基线/weightSum/viewport，以及 GridLayout 的行列数、自动顺序、默认 margin 和对齐方式。GridLayout 作为可编辑容器进入 palette；没有插件时只显示占位和启用入口，普通布局不要求下载。现有布局参数、ID/相对锚点及绘图引用仍由现有宿主模型处理；显式 Grid 子项行列/span/权重、任意项目控件、完整资源表和原 inflater 主循环尚未接入。不宣称完成整个 xml-inflater 模块。


v7另编译12份原adapter（TextView、Button、CompoundButton、CheckBox、RadioButton、Switch、ToggleButton、RadioGroup、ProgressBar、AbsSeekBar、SeekBar、RatingBar），共41份固定上游源。新增文本行数/像素行高/省略、Switch文字和尺寸，RadioGroup/ToggleButton/RatingBar SDK控件进入palette；stepSize先于rating、开关标签先于checked，以保持SDK构造顺序。原lineHeight误调用setLines已修正为API28+ setLineHeight，并补标准lines；SizeUtils默认字号转换使用SDK scaledDensity；disabledAlpha私有反射路径删除且明确不暴露。其他绘图/状态色/资源ID原handler仍不对外开放，不声称完整控件属性已迁移。


v8通过SDK D8转成ART的132份类文件来自既有远程编译并公开的XML/tooling固定JAR；SHA与每类字节锁定在resource-binary-lock.json。原ConfigDescription/ResTableConfig完成限定符解析、匹配和排序；SDK投影接受Configuration，不复制匹配规则。对应10份AndroidIDE/AOSP源、Guava/AndroidX Collection/注解源码与许可随交付，完整输入组件源码可从原release取得。独立JVM依赖不在本地编译。SDK源码复现需提供相同摘要的两个输入JAR：`--xml-component ... --resource-tooling-component ...`，默认从build/ide-components读取。


限定符接入使用原ResourceTable的自然配置顺序再调用isBetterThan，不能用文件名遍历顺序。请求脚本通过原LocaleData推断。原match比较错误（与候选脚本比较，应与settings.localeScript比较）已在6022 XML输入v4的编译副本修复，5项定向测试通过；原字节保留，另收录对应编译副本和适配JSON。SDK适配器位于同包以合法调用原包级API，不使用反射。


v9另编译原EditText、AutoCompleteTextView、MultiAutoCompleteTextView、CheckedTextView、ImageView、ImageButton、Space七份adapter，共48份上游源/27个adapter。固定SDK注册表接入原handler继承，支持自动完成提示/正数阈值/下拉尺寸、图像基线/裁剪/最大尺寸及字面颜色tint/mode；CheckedTextView的checkMark引用继续使用宿主已有绘图快照。颜色桥接只接受已解析字面值与@null，不支持ColorStateList XML。输入预览禁止焦点和独立View状态保存，不绑定项目Adapter/Tokenizer或运行项目代码。

原AutoComplete handler直接调用setThreshold：SDK XML构造器允许0，而公开setter将0改成1；因此暴露值限定1..1000，0明确提示而保留XML，不用私有反射。下拉width/height编译副本补match_parent/fill_parent/wrap_content三个SDK标准尺寸；资源ID/dropDownAnchor、项目候选数据、状态色和其他未连接handler仍不暴露。


v10新增原ViewAnimator/ViewSwitcher/TextSwitcher/ImageSwitcher/ViewFlipper五份adapter，共53份上游源/32个adapter。SDK容器原生切换、animateFirstView、measureAllChildren、ViewFlipper autoStart/flipInterval通过原handler接入。宿主只做子项准入：switcher最多两个直接子项，TextSwitcher要求SDK文字控件、ImageSwitcher要求SDK图像控件，include在现有展开后按实际控件检查；非法已有XML保留并提示。预览flipInterval限定100..60000ms，资源动画/项目ViewFactory等仍不接入。自动翻页使用SDK自身attach/detach生命周期，不新建定时器。


## v13 local fonts

The resource-only preview accepts local TTF/OTF bytes and local font-family XML in selected source sets. The existing original AGP merger selects opaque bytes; SDK Typeface.Builder validates files and native AAPT2/Resources/FontResourcesParser/LayoutInflater load and render them. No SFNT decoder, font selection model or renderer is added; the wrapper only restricts allowed XML references. Families reference direct local binary font resources only, maximum32 entries. Downloadable providers, font collection/WOFF inputs and family-to-family/alias chains remain outside this scope. Existing 1MiB binary,64KiB XML and aggregate resource bounds remain. Host APK only gains bounded transport/inventory/property selection, while compilation/loading stays in the optional DEX. Validation and delivery evidence is maintained in the host migration change record.

Android TextView deliberately skips TypedArray.getFont in a restricted Context (verified against android-15.0.0_r1 TextView source). Only validated resource-only archives containing local fonts enable unrestricted font lookup; compile-time font-provider/reflection/active-attribute rejection, boot ClassLoader, SDK View whitelist and disabled input remain. Archives without fonts retain the prior restricted Context.

## Editable image archive bridge v14

LayoutArchivePlugin.Images is an optional shared ABI. The existing validated SDK archive-opening path is factored out of system inflation, and openImages opens only resources without constructing Views. The facade resolves drawable/mipmap IDs through original Android Resources, returning fresh mutate() instances. SDK AAPT2 owns PNG/JPEG/WebP/nine-patch compilation, density and mipmap selection; no new decoder, nine-patch parser or resource ranker is added. close releases the facade's Context reference; existing Drawable/Resources objects retain normal Android-managed lifetimes, without closing AssetManager instances that the framework may share.

The host prepares a private bounded archive on explicit drawing-resource load, retains it only while the designer is open, and removes its files on cancel/dismiss/recreation or failed preparation. Each widget gets an independent drawable. The editable bridge resolves nativeImages inventory entries plus local drawable XML under the root theme. Binary images with local theme overlays explicitly defer to system preview; XML drawable overlays keep the existing original adapters. Existing XML adapters also remain available when archive preparation fails. Closing the designer releases its archive. After an explicit initial load, Activity recreation rebuilds the archive asynchronously without another user request. Font rendering in the editable canvas and a complete original inflater are not claimed here.

## Original TextView compound drawables and links v15

The six original TextView compound drawable handlers now use the existing shared image callback. Compile copies use SDK intrinsic bounds and relative Start/End setters; upstream source bytes remain unchanged. Local and public framework drawable/mipmap references, literal colors and @null pass through the bounded snapshot resolver. Each invocation obtains an independent Drawable. No decoder, resource ID transport or new rendering implementation is added. Framework-only compound references also request the editable image archive, including automatic reload after Activity recreation.

Original autoLink/linksClickable/marqueeRepeatLimit handlers are exposed through validated standard flags/booleans/bounded numbers and marquee_forever. linksClickable is configured before autoLink, then the existing text is reassigned to let SDK Linkify create spans. Editable preview remains non-focusable and touch events select/drag widgets rather than opening links. Local theme archive limits remain those of v14; resource fonts and multi-state text colors are optional enhancements absent from the pinned original handlers, not claimed here.

Compound attributes are dispatched as one immutable XML group through the optional applyDrawables ABI. The SDK adapter applies original physical handlers first, then invokes both original relative handlers if either relative XML value is non-null. Android's RTL-aware XML constructor replaces both horizontal slots as one pair; missing relative slots stay null rather than falling back to physical values (TextView.setRelativeDrawablesIfNeeded/Drawables.resolveWithLayoutDirection). When both relative values are absent/null, physical slots remain. The host rebuilds snapshots when XML/configuration changes; this API does not claim arbitrary incremental mutation of TextView's private drawable state. Preview children receive their resolved parent direction before detached SDK construction. Native comparison contexts opt into RTL as the existing preview Context does, since the host application intentionally disables RTL globally.

## Original AdapterView controls v16

Six further pinned sources compile as the optional SDK runtime: AdapterViewAdapter, AbsSpinnerAdapter, SpinnerAdapter, AbsListViewAdapter, ListViewAdapter and GridViewAdapter. The original three-item sample generator and simple_list_item_1 ArrayAdapter implementation remain the default palette content, exposed by a compile-copy factory instead of the original ViewImpl applyBasic wrapper. Original entries handlers use a small stringArray callback into the existing resource archive's Android Resources.getStringArray. Local @array references only; at most64 nonnull entries,256 UTF16 units per entry and8192 total. No array resource parser, project Adapter, binding runtime or resource ID transport is added. Spinner retains the original list-item row choice and dropdown row resource; native XML Spinner's distinct default row layout is not claimed.

Original list/grid/spinner handlers are exposed with bounded counts, dimensions, flags and drawable snapshots. Compile copies use SDK density for ListView's default divider dimension and standard popup dimension aliases. Divider height is applied after divider, as the XML constructor does. AdapterView widgets are leaf nodes in the editable hierarchy; their SDK-generated sample children are never XML identities. Existing invalid direct XML children are preserved and warned about. The preview disables focus, independent View state and child focus, and intercepts widget touch for designer selection/drag. It does not open project popups or execute application adapters. Local theme array snapshots remain explicitly unsupported, matching the current root resource facade boundary. spinnerMode, project datasets, RecyclerView and custom adapter classes are outside this original-handler subset.

Collection contexts provide a fresh SDK LayoutInflater with only TextView/CheckedTextView row constructors. This preserves preview RTL and prevents inherited host Activity/AppCompat factories from replacing the original Android sample-row widgets. Row resource IDs remain the original fixed Android layouts; project row layouts are never accepted.

The host preserves AdapterView SDK background padding when no explicit padding is provided; optional gravity flags are forwarded to original Spinner/GridView handlers. The scalar bridge does not reset native logical padding before RTL resolution.


## Original SDK clocks v17

The pinned Chronometer/TextClock/DigitalClock adapters join the fixed SDK registry with inherited TextView handlers. countDown/format, format12Hour/format24Hour/timeZone run in the original handlers; raw source bytes remain unchanged. SDK clock output is preserved instead of being reset by the host's generic empty text initialization. Explicit android:text is retained in XML and warned about, because the clock owns its displayed text. Chronometer is never started by the preview; no custom ticking thread is added. TextClock and DigitalClock keep original SDK attach/detach registration and scheduling.

Chronometer format accepts literal text, at most one %s and escaped %%, maximum256 UTF16 units, preventing Formatter width specifiers from allocating unbounded output. Time zones accept fixed SDK IDs and bounded GMT offsets; unknown IDs are rejected instead of silently changing to GMT. Date/time pattern strings retain the existing256-unit widget bound. Clock views remain designer-selectable SDK widgets, without application callbacks or changing system time/time zone.

Chronometer.setFormat only stores its pattern and does not redraw a stopped counter. Its compile-copy handler reapplies the unchanged public base after setting format, letting SDK updateText render the new pattern immediately without starting a ticker or resetting the time origin. TextClock native comparison calls its public refreshTime before measuring a detached XML-created reference, since setters and attachment normally perform that refresh.

## Native generated leaf widgets v18

The unchanged NumberPickerAdapter and CalendarViewAdapter compile with their original LinearLayout/FrameLayout inheritance. NumberPicker declares no extra handlers upstream: min/max/value are not invented XML controls. Calendar's original parseDate function is extracted from the complete pinned basicParseUtils.kt into its compilation copy; it retains SDK TextUtils digit checks and SimpleDateFormat semantics, with only unused imports and logging removed. Date admission limits MM/dd/yyyy or numeric epoch inputs to the1900–2100 range before dispatch. First-day/week counts and scalar colors use original handlers.

Named public SDK constructor styles pass through small additive WidgetPlugin APIs: seven CalendarView styles and two Material NumberPicker styles. Legacy Calendar fields require an explicit legacy style; Material mode reports unsupported legacy fields instead of silently pretending those SDK no-ops render. SDK constructors and private child layouts use a fresh LayoutInflater limited to bootstrap View classes, without inheriting Activity/AppCompat factories. Existing fixed list row inflation stays unchanged.

Preview subclasses retain native drawing/measurement while intercepting touch, generic motion, keys and native click/long-click actions. The host binds selection/drag to the outer XML identity, disables focus/state/accessibility on generated subtrees, and excludes those SDK children from model rendering. Named style changes rebuild the widget. The resource-only system inflater reuses the same read-only native subclasses with its compiled AttributeSet. No date renderer, calendar model, wheel renderer, custom timer or application code is introduced. More SDK versions/locales and arbitrary project style parents remain outside this bounded constructor bridge.

## Graphics/media leaves v19

Four unchanged original adapters (SurfaceView, TextureView, VideoView and QuickContactBadge) and the actual original DesignerTextureView are compiled into this optional SDK plugin. Its annotation-only StyleRes dependency is removed in a compilation copy. TextureViewAdapter's original postCreateAttrHandlers removes background/foreground; its original factory hook is removed from the slim ABI and the fixed registry constructs the original DesignerTextureView directly. Runtime dispatch maps that subclass back to TextureView. No project Surface producer, media URI handler or video playback is supplied by these original adapters: the host explicitly labels the preview as an SDK surface only.

The original core/resources ic_android.xml is SHA-pinned separately in widget-resource-lock.json, generated as a Java string and rendered through the already ported VectorMaster for the default QuickContact image. It is a resource input, not an extra compiled upstream source. No new rendering algorithm or contact lookup is added. Editable and resource-only frontends clear QuickContactBadge's SDK OnClickListener before exposure. Designer selection/drag remains available. Surface/Texture/Video are model leaves with bounded160x120dp palette defaults; QuickContact defaults48x48dp. SDK attach/detach owns surface and texture lifecycle; no media/timer thread is introduced. Texture background/foreground remain in XML and produce unsupported-field warnings in the editable frontend. The resource-only frontend uses the same original DesignerTextureView to ignore those unsupported SDK setters; its resource snapshot remains unchanged.

## Analog clock and gesture overlay v20

The original AnalogClockAdapter and GestureOverlayViewAdapter compile into this SDK plugin. Analog tint/BlendMode/timeZone handlers retain their original API31 boundary; earlier Android versions use the SDK AnalogClock with generic View handlers and warn about unavailable specific attributes. No clock drawing or ticking implementation is copied. SDK attach/detach owns receiver/ticker lifecycle.

Gesture public setters remain original, including scalar float stroke width (matching SDK XML), flags, thresholds, orientation, colors and fadeOffset. The original private ReflectUtils mFadeDuration mutation is explicitly excluded in a compilation copy; editable XML retains and warns about fadeDuration, while the native archive constructor can still read the original SDK attribute. Gesture is a FrameLayout container and its children retain normal XML identity/layout.

A small SDK PreviewGesture subclass routes designer touches through GestureOverlayView's public isEnabled gate, whose audited SDK implementation otherwise records before host OnTouchListener dispatch. It reports disabled only while super dispatch runs, without changing View's enabled flag, so the SDK FrameLayout/child/listener event path remains intact and no gesture/fade task starts. The guard resets in finally. No private reflection, gesture recognizer, path renderer or event geometry dispatcher is added. This public SDK call-path dependency is tested on the existing API35 device; broader API/OEM event compatibility remains pending.

## AbsoluteLayout v21

The unchanged original AbsoluteLayoutAdapter is compiled with inherited ViewGroup handlers. The fixed registry creates the real SDK AbsoluteLayout. The existing host XML bridge uses public SDK AbsoluteLayout.LayoutParams for layout_x/layout_y in density-aware pixels, then lets Android measure/place children; no positioning algorithm is added. Unsupported margin/weight/layout_gravity fields stay in source and are warned about rather than applied as FrameLayout margins. Absolute is a normal model container with bounded160dp empty palette height, child selection and XML history; system resource preview uses the same public SDK class/constructor. Original TOP_LEFT drag strategy appends children; this port's existing container order/drop behavior remains separate from absolute coordinate property edits.

## WebView and preview disposal v22

The unchanged original WebViewAdapter now compiles with the original AbsoluteLayoutAdapter. A fixed SDK PreviewWebView is a blank viewport, not a project HTML/browser engine. No loadUrl/loadData is called. JavaScript, file/content access, network page/image loads, DOM/database/geolocation, multiple windows and zoom controls are disabled per instance. Navigation callbacks consume requests; preview events select/drag the XML container or its native overlays instead of browsing. Original generic View/ViewGroup handlers and public SDK AbsoluteLayout.LayoutParams remain the XML path; no project class loader is used.

An additive default WidgetPlugin.release(View tree) owns UI-thread disposal after host roots detach. The plugin traverses snapshots of child lists, removes WebViews from parents, removes their owned children and calls native destroy, idempotently. Public isPreviewReleased reports completion only after super.destroy returns; a UI-thread primitive liveWebViewCount diagnostic counts successfully constructed views until that native destroy completes, without retaining View/Context references. The host calls this on editable refresh/dismiss, system close/errors, and both renderers release partially-created widgets on failures. No shared WebView cache, cookie, history, storage, provider setting or user data is cleared.

The private AAPT2-generated resource APK no longer goes through getPackageArchiveInfo, whose temporary package parser assets failed late WebView resource-path registration on the tested API35 device. Known package/sourceDir/uid/min26/target34 metadata is supplied explicitly. The Android binary XML reader uses the root layout TypedValue.assetCookie to select this exact APK (WebView shared-library assets also contain manifests), and verifies the generated manifest package, no-code application, SDK values and absence of components; the ZIP must contain no DEX and must contain manifest/resource table, and the root layout ID must belong to the expected package. API31+ uses the public configured PackageManager resource API; older SDKs retain the public legacy Resources constructor. Boot-classloader view filtering and restricted/font archive contexts remain unchanged. SDK35 feasibility probes passed both no-package-parser resource paths; older/OEM runtime coverage remains pending.

## Original inflater model core v23

Twenty-one original SDK model/factory/helper source inputs join the plugin: IView/IViewGroup, IAttribute/INamespace, their mutable/immutable/forwarding implementations, IncludeView, LayoutFile, DefaultComponentFactory/IComponentFactory, LayoutStrategy and the original newAttribute overloads. Raw bytes remain pinned. IViewAdapter restores original namespace admission, supportedAttributes, apply/doApply and hooks; original required-attribute and group strategy/child admission methods now compile, including the TextureView creation hook. Current widget applyDirect creates a bound original ViewImpl through the original default factory and adds the attribute, executing ViewImpl.applyAttribute -> original IViewAdapter.apply -> original handlers. Its last result is observed for the existing Boolean ABI. No parallel attribute model or namespace parser is introduced.

Project-global Lookup keys are omitted in compilation copies. Factory and adapter references bind explicitly to each model; only the original two newAttribute helpers are extracted from inflaterUtils, not its file/project parsing functions. NamespaceImpl keeps data semantics without Parcelable/Parcelize because these SDK models do not cross the host ABI. SDK namespace constants are inlined, and logging-only SLF4J references are removed. Mutable SDK models hold no global View/Context registry. Original highlight foreground restoration reuses SHA-pinned bg_designer_view.xml through the already ported shape parser; its two fixed transparent/colorPrimary references use public SDK theme values. The original semantic mutation/listener and parent/child implementation bodies are retained.

The current host still builds XML layout structure with its validated preview frontend; per-field calls use private preview LayoutFile identities and fresh original model wrappers. Persistent original model trees, source file/module/resource identity, original applyBasic/palette metadata and LayoutInflaterImpl's XmlProcessor loop remain the next integration stage. The immutable wrappers preserve their upstream listed mutation guards; they are not a security boundary for the underlying SDK View. No claim of a full module migration is made by restoring this model layer. Fixed remote JVM dependencies remain unchanged.


### 原 XML 处理器：ART v24 已交付

真实可编辑预览的主布局/include快照已接入原AndroidIDE/AAPT XmlProcessor→protobuf XmlNode，通过小SDK桥转为渲染DOM；编辑原文、序列化和历史不变，旧插件无该能力时沿用现有路径。JVM解析核心直接取既有远程XML/tooling固定JAR字节，经SDK D8打包，本地未编译独立JVM组件。新增固定反射消息bundle和19个SHA锁定JAXP资源，原factory禁用DTD/外部实体并串行使用；SDK预检限制完整文档、大小/事件/节点/深度/属性及取消。原aapt:attr产生多个资源时明确报错，完整内联资源桥仍待。依赖来源含51份已保存AAPT/resources输入与远程对应源码包URL/摘要。

两条ART专项通过：真实原解析器别名/外namespace、Unicode/实体文本、独立快照、非法XML/DTD/外实体/大小/深度/节点/取消，以及主/include实际预览；受影响真实设计器选择/重建/编辑/撤销/回收通过，零新同步/Gradle构建，用户五工程/偏好不变。JAR 1,399,784字节/源码ZIP 3,094,812字节新目录字节复现、公开匿名核验，173旧资产未覆盖、release共176项。宿主48,897,320字节/17DEX/15,698类，字节数不增，解析核心未入主包。完整LayoutInflaterImpl主循环、持久原模型树/真实module资源接口、applyBasic/palette仍待。见evidence/original-xml-verification.json。


### 原模型树生命周期：ART v25 已交付

可编辑预览中，每个已知XML控件在一棵渲染树生命周期内持有同一个原DefaultComponentFactory/ViewImpl/ViewGroupImpl及adapter，源快照属性/namespace复制入原模型；同一原属性在分发中更新，值回调每次调用后换成无宿主引用的sentinel。原ViewGroupImpl.addChild实际执行原生插入和模型父子记账，原LayoutFile绑定选中主文件/资源名，include明确保留快照资源身份。宿主keyed tag记录所属插件实例，先detach后按子树回收，即使关闭时未传plugin仍能释放旧owner；不使用全局View表，也不保留DOM。容器拒绝创建好的子控件时立即释放，避免WebView/模型遗留。未知占位/SDK内部子节点不伪造源模型：父模型与原生children不完整时保留宿主append顺序，防止后续已知子节点被原索引提前插入。

两条ART专项通过：真实预览原模型/native层级与父身份、主/include源身份、同模型/属性复用、外namespace保留、回调作用域结束、多棵树独立回收、未知占位顺序、拒绝WebView后live计数/模型归零；受影响真实设计器选择/重建/编辑/撤销/关闭回收通过，五工程/偏好保留。JAR 1,401,413字节/源码ZIP 3,098,363字节新目录字节复现并公开匿名核验，176旧资产未覆盖、release共179项。宿主48,897,380字节/17DEX/15,698类，可选模型实现未嵌入。此处持久为渲染树存续期，不是跨刷新/历史的可变源模型缓存；完整原LayoutInflaterImpl主循环、模块资源接口、applyBasic/palette与宿主拖放策略替换仍待。见evidence/preview-tree-verification.json。


### 原 LayoutInflaterImpl 递归主循环：ART v26 已交付

新增8份原SDK输入，合计103份：ILayoutInflater/LayoutInflaterImpl、InflateException、3份事件源、IDTable和WidgetTable。真实可编辑预览默认由原inflate/doInflate/onCreateView接管逐节点创建、namespace设定、递归、原模型挂接及后序OnInflateViewEvent，宿主已拆为单节点创建/属性准备/参数准入/完成回调；旧递归仅在插件缺失能力时兼容保留。原XmlProcessor处理选中后已展开的快照，WidgetParser/DefaultWidget/WidgetType取既有远程固定字节；未本地构建独立JVM组件。全局Lookup/startParse改为显式SnapshotModule，原IDTable改每实例并在close清空；默认ViewFactory引用换公开SDK构造/参数桥，原ViewFactory不计编译复用。原未知View hook开放给既有占位构造，原ViewGroupImpl native子节点offset保留标签/SDK内部孩子顺序。

不是完整原始项目/资源路径：include/merge/主题/样式先由宿主资源快照展开，原applyAttributes覆写为既有受限属性/参数回调，再由原ViewImpl/adapter分发；原完整AbstractParser、原始文件include/ID/模块资源语义和applyBasic/palette仍待，未伪造原AndroidModule。源路径只作元数据，不由插件打开。

3条ART专项通过：12次真实原onCreateView调用栈与子先父后事件、源/属性/树复用、未知占位顺序、调用前后回调失败/取消/重复快照拒绝及Web/模型回收；针对先挂接再递归的RadioGroup checked层级、RelativeLayout ID规则及实测位置、Grid容量拒绝Web回收、NumberPicker内部子节点不当XML膨胀通过；真实设计器选择/重建/编辑/单步撤销/关闭回收通过。五工程/偏好保留。首轮因验证脚本读取可变打包输出而在装载前404，已换摘要交付原件、仅修复自有候选缓存并定向重测，见cache-repair记录。

JAR 1,414,014字节/源码ZIP 3,122,715字节独立目录字节复现并公开匿名核验，179旧资产未覆盖、release共182项。宿主48,897,380字节/17DEX/15,703类，较v25字节数不增，引擎未嵌入。见evidence/original-inflater-verification.json。


### 原 include/merge 资源边界：ART v27 已交付

宿主在可见children旁保留解析后的include/merge结构；按需resourcesProtocol=1将其交给原onCreateIncludedView/onCreateMergedView，0仍送展平快照兼容旧引擎。SDK SnapshotModule复制精确引用/processor表，以内部别名连接每次include的独立原XmlProcessor结果，原代码负责资源跳转、调用方LayoutFile恢复、IncludeView父模型替换与merge直接挂接；源路径仅元数据，不打开文件。编译副本让LayoutFile跟随当前ResourceFile.Source，单节点merge也不包装/不套include参数。原include包装保留作者属性，已由宿主准备好的主题/参数不二次执行或重置。现有可见路径、历史与拖放列表不变，空merge边界也保留。

两条ART专项通过：15次创建处于原include调用栈、6次处于原merge调用栈；重复/嵌套include、主merge、空/单节点merge、完整/缺半include尺寸、原IncludeView及原属性、RadioGroup重挂接、旧协议展平、循环提示及include内失败回收通过。真实设计器显式启用插件，断言IncludeView/单merge模型类型，并与原生Android的9节点主题/文字/颜色及include尺寸/边距对照；属性选择、重建、编辑器单步undo/redo、保存与资源/Manifest不变通过，零Gradle同步。五工程/偏好保留。

JAR 1,415,173字节/源码ZIP 3,125,026字节独立目录字节复现并公开匿名核验，182旧资产未覆盖、release共185项。宿主48,897,380字节/17DEX/15,706类，较v26字节数不增。原始项目/完整AbstractParser、有效样式准备与实际ID分配仍在宿主/快照接口；原IncludeView.removeFromParent委托embedded而父表存wrapper的模型API待修，当前生产删除/历史/teardown不走此API。applyBasic/palette和资源实时失效/归属继续处理。见evidence/original-include-verification.json。


### 原ID解析/布局规则与checkedButton：ART v28 已交付

原IDTable记录生成的原生预览身份，原viewParseUtils.parseId与basicParseUtils.parseResourceReference进入实际ID/RelativeLayout目标解析；tryParseReference通过小Java桥调用原远程ResourceUtilsKt字节，未另造引用解析器或本地构建JVM组件。编译副本注入每渲染/声明/兄弟作用域表，解析失败尊重fallback；原ViewAdapter.id和relative参数处理器真正赋值View.id/原生规则。现有宿主重复/缺失/自身/循环校验选择安全规则，不把作者引用改成内部ID。原RadioGroupAdapter.checkedButton在子节点挂接后执行，支持@null；目标必须是唯一直接RadioButton，缺失/重复/非radio保留当前状态并提示。属性引用选择器复用当前资源展开，包含include内RadioButton。原IncludeView.removeFromParent修正为移除父表持有的wrapper，原生/模型层级一致，重复移除无副作用。ID表在最后一棵所属树释放时清空，值回调每次分发后归还。

两条ART专项通过：原生生成ID及原规则、include前向锚点/实测几何、checkedButton覆盖子默认/清空、重复/循环/self/missing保护、原IncludeView移除、两棵树ID隔离及最后释放、拒绝框架/外包/错误类型ID、源引用不变；真实界面选择include中的ID、撤销/重建/单步编辑器历史及保存原引用通过，包含资源不变、零同步/项目构建，用户五工程/偏好保留。JAR 1,417,689字节/源码ZIP 3,128,912字节独立目录字节复现并公开匿名核验，185旧资产未覆盖、release共188项。宿主48,897,380字节/17DEX/15,712类，较v27字节数不增。此处为生成的预览ID，不是链接后的project/framework R.id；原inflater导出符号表与本预览身份表仍分开，完整原AbstractParser/项目资源接口、applyBasic/palette及实时失效/归属继续处理。见evidence/original-ids-verification.json。


### 原UiWidget控件面板与默认属性：ART v29 已交付

恢复原IViewAdapter.getUiWidgets/createUiWidgets、43个具体适配器的44个原UiWidget（含横/纵LinearLayout）及5份原applyBasic。原模板真实创建SDK View/原模型/布局参数，提取原默认text/checked/统一8dp padding与属性，finally回收临时原生树/WebView；真实预览执行原applyBasic，缺失属性保留其默认，作者显式text/checked优先。元数据由固定源码生成，未带分组注解的ProgressBar/ToggleButton同样保留；String资源键替代原R句柄，固定43个原图标通过既有向量引擎显示，primaryIconColor映射上下文textColorPrimary；原简中没有控件标签翻译，按原英文回退。标签/图标/模板/引擎均在插件；宿主只持小ABI、字符串key的Spinner与交互，旧插件和AbsoluteLayout/include仍兼容。新增模板一次文档事务，保留原surface/collection可见尺寸预设。

两条新ART专项通过：44模板真实构造/属性/回收、原native默认与作者覆盖、图标与标签回退，真实Spinner横向布局/CheckBox、每次添加单步undo/redo、重建、单步编辑器历史及保存；零项目构建/同步，用户五工程/偏好保留。JAR 1,433,925字节/源码ZIP 3,204,789字节独立目录字节复现并公开匿名核验，188旧资产未覆盖、release共191项。宿主48,897,380字节/17DEX/15,714类，较v28字节数不增。完整AbstractParser/项目资源与链接R.id、资源/Manifest实时失效和归属仍待，未计完整设计器完成。见evidence/original-palette-verification.json。


### 原AAPT values表/类型解析与数组：ART v30 已交付

SDK插件增加实际运行的原TableExtractor/ResourceTable/ResourceEntry/ResourceValues/IResourceTable字节，来自既有SHA固定的远程XML/tooling输入；当前打包1,011个远程资源依赖类、56份固定对应源码，原SDK输入仍104份，未本地编译独立JVM组件。补齐ResourceVisibility固定源码，org.w3c.dom/org.xml.sax由平台提供，不重复打包。OriginalValues只接收有界选中values XML，用原表存储、原match/isBetterThan逐资源选择配置；只读快照不持Context、不打开Source路径，与原XmlProcessor在同一共享JAXP factory监视器内关闭DTD/外部实体。

源/合并资源快照实际使用原标量结果：字符串转义/Unicode/别名、十六进制和负整数、布尔/颜色/尺寸。类型化字符串引用保留至最终native setter，避免\@string/x字面量被二次解引用；原数组直接交给原widget handler及原生Spinner/ListView，不再为纯字符串数组创建aapt图形档案。样式/主题条目仍保留现有有界宿主parser；不猜测外部namespace、框架或链接后ID。老插件compile默认为null继续兼容，原values编译失败会提示并保留既有有界回退。

两条新ART专项通过：真实原表解码、locale/night逐名称选择、typed值/字面引用、不可变快照与新数组、DTD/非法根/坏XML/重复/取消保护；真实界面转义文字/颜色/数组、无native档案、资源事件重载、草稿undo/redo/重建、单步编辑器历史及保留引用保存通过，零项目同步/构建，五工程与偏好保留。JAR 1,483,634字节/源码ZIP 3,217,882字节独立目录字节复现并公开匿名核验，191旧资产未覆盖、release共194项。宿主48,898,412字节/17DEX/15,722类，较前一资源重载宿主字节数不增，可选原表/提取器未嵌入。完整AbstractParser/basicParseUtils绑定、原style-bag/项目namespace/框架表与链接R.id继续处理。见evidence/original-values-verification.json。


### 原AbstractParser/基础解析与选中表查找：ART v31 已交付

新增固定原AbstractParser与lookup.kt，原SDK输入106份。真实IViewAdapter经仅绑定/弹窗扩展的AdapterValues继承原AbstractParser；原basicParseUtils和lookup函数体编译到实例BasicParserRuntime/BasicParseLookup，SelectedValuesModule每次借用当前不可变快照的真实原ResourceTable接口，无全局ProjectManager/Context。原未限定名搜索、类型resolver、配置选择实际进入原生赋值，匹配类型的原模型属性保留@integer/@dimen等引用。只有原widget注册属性延迟至原setter，宿主Progress/include/layout参数继续原准备路径，旧enum/兼容输入保留字面量。

SDK编译副本修复原digits-only整数与首字符数字尺寸分支，支持符号/十六进制和符号/前导小数尺寸，保留零/wrap/match及XML像素尺寸取整；显式空字符串、原数组item别名和@null颜色别名正确保留。AAPT makeNull为空Reference，不能当缺失引用。ID继续原作用域表回调；图形继续已有验证快照，不打开FileReference路径；框架gravity attr缺失时明确用现有flags回调，不伪造框架表。回调finally归还NO_VALUES，SDK sentinel显式实现共享方法以兼容宿主desugar；旧rawValues/compile可选方法有缺失保护。

三条ART专项通过（两条新用例+直接受影响44模板核心回归）：反射确认真实parser声明于原基类，原查找/float/long/int/bool/color/尺寸/数组/date/ID及图形边界赋值、十六进制literal、原模型保留引用、literal clock/数组、null tint、异常后无快照和树回收；真实界面资源重载、草稿历史/重建、保存原引用及资源源文不变；44原UiWidget模板仍能创建/释放，零项目同步/构建，五工程/偏好保留。JAR 1,496,313字节/源码ZIP 3,228,719字节独立目录字节复现并公开匿名核验，194旧资产未覆盖、release共197项。宿主48,898,412字节/17DEX/15,723类，较v30字节数不增，原解析实现未入主包。原style-bag/项目namespace/框架表与链接R.id及更广模块/设备语义仍待，未计完整AndroidModule完成。见evidence/abstract-parser-verification.json。


## v32 selected original style bags

OriginalValues exports selected original Style/Entry objects through the explicit optional StyleSnapshot API: original parent/inference, resolved namespace keys and Item literal/reference tags. The host consumes these bags instead of DOM-derived styles when available; only older plugins retain the bounded DOM fallback. RawString finalization calls the existing remote-built XmlStringBuilder. Render clones carry immutable DOM userData for typed string attributes through parent/default/theme merging, include clones and native setters; metadata never enters author XML or history. Explicit TypedValues/LiteralInput capabilities avoid cross-DEX default-method ABI assumptions.

Limits: 128 styles, 64 items per bag, 1024 total, 4096 characters per value, 16 parent/reference depth. Full project/framework/dependency linking and linked IDs remain outside this selected snapshot surface. Original TableExtractor removes enclosing quotes from RawString before storage; exact quoted whitespace metadata still needs a remote compiler extension. No independent JVM source is compiled locally.


## v33 original cooked style text

XML v5 (remote Linux JAR, pinned in resource-binary-lock.json) now preserves original flattenXmlSubTree.styleString.str as optional RawString.cookedString before raw quote stripping. Clone preserves this metadata, while raw value/equality/flattening stay compatible. StyleSnapshot consumes that exact text; the v32 second XmlStringBuilder pass is removed. Quoted spaces, ordinary collapsed spaces, escaped references, Unicode/quotes/newlines and clock formats survive style/theme/include/native assignment. Corresponding independent JVM sources are published separately at the exact URL/SHA in the lock; their ZIP stays remote. The SDK archive remains independently reproducible against the pinned JAR.


## v34 selected module namespace

Explicit ModuleCompiler/ModuleSnapshot capabilities bind the unnamed original ResourceTablePackage to the selected original AndroidProjectMetadata.namespace. Original entries, configuration selection, references and lookup remain live; qualified scalars/arrays/style parents resolve only for this actual package. applicationId and unknown dependency/framework packages never alias it. Host structural style/include/drawable ownership adapters localize only that namespace; typed string literals stay untouched.

ModuleResources compiles source against its actual namespace, then uses native AAPT2 --rename-manifest-package to keep the resource-only Manifest under com.termux.ide.preview.resources. Bounded generated namespace metadata lets the platform binary XML reader discover and verify the actual table package, also checked against the root resource's private archive cookie. The ApplicationInfo/context package remains private; no PackageArchiveInfo, project ClassLoader or installation is introduced. Unnamed callers retain their old behavior. Includes/font references are checked in the declared package before existing cycle/binary-font validation.

This delivers the selected module package, not dependency/framework tables or real application linked IDs. Qualified ID handling and further module metadata remain pending. Independent JVM inputs are the unchanged remote XML v5 and fixed tooling JARs.


## v37 native widget construction and v38 parent parameters

v37 uses bounded AAPT2 attribute probes and actual Resources.getXml binary AttributeSet objects with platform two-argument constructors. Original first model binding skips palette defaults only after that native construction; normal palette insertion keeps original applyBasic. Current unsaved designer XML participates in snapshots, and model changes reprepare the archive. Native XML/explicit style/default style/theme priority, fonts and root/local/sibling scopes are kept.

v38 delegates layout parameters to the actual parent's generateLayoutParams, including the platform include-primary then included-root fallback. Resource scopes belong to the parent, independent of child View theme overlays. Existing original ID callbacks still remap RelativeLayout anchors into preview identities; application/dependency linked native IDs are a separate pending capability.


## v39 private native ID identity

The SDK archive exposes ID lookup through its own Android Resources, allowing the real selected module namespace and framework references without inventing dependency-package aliases. Local and framework IDs with the same entry name remain distinct. An explicit LinkedIds ABI binds those validated native integers into the original per-preview IDTable; generated-only bind stays restricted. Original parseId, ViewAdapter and RelativeLayout/RadioGroup handlers still perform assignment. The host only canonicalizes resource identity for sibling matching, preserving source XML and original models. Native RelativeLayout anchor rules are cleared before the existing duplicate/self/cycle checks reapply accepted original handlers.

This does not load arbitrary dependency resource packages, project R classes or custom Views. All IDs belong to the private AAPT snapshot or framework; independent snapshots retain their own Android Resources and model lifetimes.

## v40 independent project and AAR values tables

The SDK plugin copies the SHA-locked OriginalModuleResources class from XML v9 built on6022. Its four original AndroidModule table-selection methods run against immutable current/source/external tables; only the upstream unconditional empty-list return is corrected. The complete AndroidModule and registry lifecycle are not included. SDK reproduction additionally requires `--module-graph-component` with the exact XML v9 JAR recorded in resource-binary-lock.json; this JVM class is never compiled locally.

Actual selected project namespaces and original tooling Manifest package extraction identify each dependency. Original AAPT tables keep package context through scalar aliases, array items and style parents/items. Qualified widget entries use that same selected snapshot; older runtimes retain local-only admission. Application/dependency linked binary IDs and arbitrary dependency XML drawable/native archive ownership remain unsupported. A failed native archive still reports its limitation while the original editable scalar/array setters can render supported values.


## v41 independent native values packages

PackageResources receives the already admitted immutable project/AAR values snapshots. Original AAPT TableExtractor references order package compilation; native AAPT2 creates actual separate private preview tables and checks symbol visibility. It does not make private symbols public. Unknown package dependencies, duplicate namespaces and dependency cycles fail explicitly. Application R IDs are not loaded or synthesized: package IDs belong only to these temporary preview APKs. Arbitrary dependency XML drawable/layout/font files are outside this values-only transport.

The private receipt binds the main APK and each split to size/SHA, namespace and package ID; all paths are fixed private task children. Public PackageManager split resource loading constructs the same Resources used by native View constructors, themes and arrays. Every package table and its Manifest are checked using its actual root asset cookie, avoiding the default cookie selecting another split. No resource APK is installed and no project DEX is accepted. Cancellation and close retain existing process reaping and private task cleanup.

## v42 package-owned resource files

The existing package snapshot transports admitted merged XML, bitmap and font files for each selected project dependency and AAR. Android loads the separate resource archives and uses the original AAPT resource reference parser to identify dependencies in file XML. AAPT2 enforces visibility. Direct includes can cross namespaces. A package-aware include graph bounds cycles, depth and expanded node count across qualifier variants before inflation.

The v45 layout reference capability resolves static `<item type="layout">` aliases from the compiled archive through Android Resources. The editable preview uses the selected layout's resource identity to find its source and owning namespace. The include graph accounts for each reachable alias variant before inflation, including aliases that cross package boundaries.

The editable view retains the original include structure and looks up each constructor, ID and layout parameter probe in the package that owns the source. The system preview uses Android's inflater and the same resource archives. Layout XML with project-specific view classes still follows the preview's existing SDK widget restrictions. Application R IDs remain a separate concern.

## v43 linked application resource IDs

The selected AGP application link task exposes the original AAPT2 `stableIds.txt` output for that variant. The host watches the artifact and sends a bounded read-only snapshot to the preview plugin. The plugin changes the application package prefix to the preview resource namespace and passes the original resource names and numeric IDs to AAPT2 `--stable-ids` for the main archive. AAPT2 reserves those IDs and allocates IDs for new draft resources and preview helpers. Dependency archives retain their existing private package IDs. Before the first build, previews use AAPT2's ordinary ID allocation.

## v44 designer-owned resource registry

AndroidIDE's DefaultResourceTableRegistry keeps a package table until update or editor teardown. The ART adapter gives each designer its own registry and scopes it by the project's synchronized model and variant. The registry reuses unchanged original AAPT tables by package identity and complete selected values inputs. Configuration selection is applied to each returned snapshot. A successful refresh replaces the registered package set atomically. A cancelled or rejected refresh leaves the previous set intact. Closing the designer releases the registry while already issued render snapshots keep their original contents. The framework retains its existing independent weak cache.
