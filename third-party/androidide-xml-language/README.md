# AndroidIDE native XML 适配

当前交付为 v20。本目录保留早期源码快照。独立 JVM 实现、构建、测试和源码复现使用 6013，以已发布的完整对应源码为起点。[XML v20 对应源码](https://github.com/jiaxinchen-max/termux-app-packages/releases/download/ide-components/androidide-xml-language-source-be978556e486d631c4e44ec98e054856d1821608a7094a9fb493a60124a21500.zip)

v18 的资源补全每次最多接收 512 份草稿，合计最多 8 Mi UTF-16 字符，每份仍为 128 Ki 字符。

固定 `77ee1a315f34b9ed74a9da94f94a0dc276f72ff6` 的原 XMLFormatter、XMLFormatterDocument、XMLBuilder 和 TextEdit。
原始源码保存在 upstream/，构建时核对逐字节摘要。保留 GPLv3、EPL2、Apache2 和原版权声明。

薄组件在已有 native JDK17 中运行，复用原 tooling 组件中的 DOM/JAXP 和共享模型；不进入 ART。
不加载原 AndroidIDE Application 或 Android 偏好设置；src/ 中的设置适配使用四空格，分行属性，不合并注释。
固定属性换行策略消除原格式化器首次/再次调用的缩进差异。

格式化作用于未保存文本。保留 string/item、混合文本、CDATA 和 xml:space 内部原始内容；
严格解析并比较前后结构/属性/文本/注释，拒绝格式化后改变数据的结果。
输入上限128Ki UTF16，深度256，节点20000；禁用 DOCTYPE 和外部实体，不读写项目文件。
支持有界 Content-Length JSON-RPC：xml/metadata、xml/format、xml/complete、xml/shutdown；消息上限8MiB，EOF 正常退出。

工具依赖的精确大小和摘要见 `tooling-component.properties`。Tooling 二进制和对应源码独立发布。[Tooling v5 对应源码](https://github.com/jiaxinchen-max/termux-app-packages/releases/download/ide-components/androidide-tooling-source-85e19b9a31f4fbcecab2dd81d233d73f70505551c7d75b91a2e9cae496a2bd17.zip)
独立源码包首次构建会下载并验证该工具依赖；之后可以 --offline 构建。

构建与测试：`./gradlew :ide-xml-language:test :ide-xml-language:serverJar`。
组件发布构建使用 Corretto17.0.10+7、Gradle8.7 和干净源码目录。
手动 Manifest/layout 补全复用原 Lemminx DOM、AAPT TableExtractor/ResourceTable、WidgetParser。
从同步模块的资源目录和唯一 android.jar 所属平台 data/res、data/widgets.txt 构建只读资源表；
候选包括 SDK 标签、当前控件/祖先控件属性、父布局参数、实际枚举/flags/boolean、项目和平台资源引用。
命名空间依实际 xmlns 绑定；项目自定义属性只支持 res-auto，flags 只替换当前分段且去重。
返回 UTF16 start/end、file/version/projectIdentity、索引警告及候选截断状态，不修改磁盘。
最多12份草稿，每份128Ki UTF16；128资源目录、16384文件、4MiB/文件、48MiB读取、60000资源、500候选。
草稿覆盖 values/layout 文件，提取实际 @+id；资源定义冲突时拒绝猜测枚举。DTD/外部实体拒绝。
SDK 不随组件分发，缺少资源元数据会返回警告。SDK验证工具 tools/ide/verify-xml-sdk.py 只能在远程 Linux 运行。

可选 `sdkCacheDirectory` 保存跨 JVM 的 SDK 补全投影，项目资源和草稿仍逐次读取。
索引按 SDK 规范路径隔离；两级资源目录清单和 XML 内容 SHA256 决定有效性，不依赖 mtime/size。
widgets.txt 每次读取；SDK 下存在草稿时绕过缓存，避免草稿进入共享索引。
格式版本、摘要、条目/读取边界校验失败即重建，原子发布，最多保留4个16MiB索引；
仅清理本格式普通文件和中断遗留临时文件，不跟随缓存符号链接，缓存不可用时回退直接解析。
解析器或投影语义变化时必须更新 SdkResourceCache 的 MAGIC 版本。缓存仍需读取 XML 摘要，未引入持久语言进程或增量项目索引。

当前宿主模型只完整导出 main source-set 及已提供的生成/依赖目录；variant 专有 source-set 尚待原 tooling 扩展。
这仍是原资源模型的手动补全子集，尚未移植完整 XMLLanguageServer、实时诊断、其他 XML schema、命名空间自动导入或完整设置。


XML v5 preserves original flattenXmlSubTree cooked text as optional RawString.cookedString metadata before TableExtractor strips enclosing raw quotes. RawString.value, equality and flattening remain unchanged; clone copies the metadata. SDK preview uses it for exact quoted whitespace and escapes without another parser. Original source bytes remain pinned; three explicit generated compilation adaptations carry the metadata.


XML v6 linked resource table decoding passes the actual optional entry ID into the existing original ResourceGroup.findOrCreateEntry API. Same-name/different-ID entries in repeated binary package chunks remain distinct; duplicate ID/configuration still fails unchanged. Reference name indexing requires actual package/type/entry ID presence, preserving a valid explicit zero entry ID without inventing one for absent metadata. Original pinned source bytes remain unchanged; three explicit compilation-copy adaptations apply these fixes, including the existing optional type-ID argument in ResourceTablePackage.findOrCreateGroup. Same type names with distinct linked type IDs remain distinct too.


## Linked resource identities (v6)

Original protobuf decoding now passes explicit type and entry IDs into the existing original table API and never invents an absent entry ID as zero. The original source files remain fixed; only generated compilation copies change. Distinct same-name IDs remain distinct and matching duplicate identity/configuration values still fail closed.

LinkedResourceTables is a small selection adapter: the original protobuf reader, deserializeConfigFromPb and config.match filter the current product-free configuration surface before the original table decoder runs. All matching variants remain present for original isBetterThan selection. The numeric index is derived from the decoded original package/type/entry IDs, including explicit zero entry IDs. Cancellation and a 300000-configuration budget bound this path; the SDK boundary separately bounds input bytes. No SDK is installed on the JVM builder. This enables external Android DEX consumers without adding these classes to the host APK. Full XML language settings/diagnostics and dependency linked table assembly are not implied.
