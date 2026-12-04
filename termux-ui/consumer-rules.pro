# Consumer rules for the termux-ui Android library.

# External DEX implementations link to this host ABI by its original binary name.
-keep public interface com.termux.ide.plugin.api.DrawablePlugin { *; }
-keep public interface com.termux.ide.plugin.api.WidgetPlugin { *; }
-keep public interface com.termux.ide.plugin.api.WidgetPlugin$Values { *; }
-keep public interface com.termux.ide.plugin.api.ResourcePlugin { *; }
-keep public interface com.termux.ide.plugin.api.SyntaxPlugin { *; }
-keep public interface com.termux.ide.plugin.api.ThemedSyntaxPlugin { *; }
-keep public interface com.termux.ide.plugin.api.NewlineSyntaxPlugin { *; }
-keep public interface com.termux.ide.plugin.api.IndentSyntaxPlugin { *; }
-keep public interface com.termux.ide.plugin.api.IncrementalSyntaxPlugin { *; }
-keep public interface com.termux.ide.plugin.api.IncrementalSyntaxPlugin$Session { *; }
-keep class io.github.rosemoe.sora.util.IntPair { *; }
-keep class androidx.collection.** { *; }
-keep class io.github.rosemoe.sora.lang.smartEnter.** { *; }
-keep class io.github.rosemoe.sora.lang.styling.StylesUtils { *; }
# Optional syntax payload shares these Sora data types with the host ClassLoader.
-keep class io.github.rosemoe.sora.lang.styling.** { *; }
-keep class io.github.rosemoe.sora.text.** { *; }
-keep public class com.termux.ide.plugin.api.ResourcePlugin$Selection { *; }
-keep public interface com.termux.ide.plugin.api.LayoutArchivePlugin$Images { *; }
-keep public interface com.termux.ide.plugin.api.LayoutArchivePlugin { *; }
