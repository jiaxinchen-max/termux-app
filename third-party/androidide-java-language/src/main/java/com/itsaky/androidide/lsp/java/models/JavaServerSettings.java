/*
 *  This file is part of AndroidIDE.
 *
 *  AndroidIDE is free software: you can redistribute it and/or modify
 *  it under the terms of the GNU General Public License as published by
 *  the Free Software Foundation, either version 3 of the License, or
 *  (at your option) any later version.
 *
 *  AndroidIDE is distributed in the hope that it will be useful,
 *  but WITHOUT ANY WARRANTY; without even the implied warranty of
 *  MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 *  GNU General Public License for more details.
 *
 *  You should have received a copy of the GNU General Public License
 *   along with AndroidIDE.  If not, see <https://www.gnu.org/licenses/>.
 */
package com.itsaky.androidide.lsp.java.models;
import com.google.googlejavaformat.java.JavaFormatterOptions;
/** Compiled original JavaServerSettings methods; only preference transport is adapted. */
public final class JavaServerSettings {
 public static final int CODE_STYLE_AOSP=0, CODE_STYLE_GOOGLE=1;
 private final boolean google;
 public JavaServerSettings(boolean google){this.google=google;}
 private int getCodeStyle(){return google?CODE_STYLE_GOOGLE:CODE_STYLE_AOSP;}
 public JavaFormatterOptions getFormatterOptions() {
    return JavaFormatterOptions.builder().formatJavadoc(true).style(getStyle()).build();
  }
 public JavaFormatterOptions.Style getStyle() {
    if (getCodeStyle() == JavaServerSettings.CODE_STYLE_AOSP) {

      return JavaFormatterOptions.Style.AOSP;
    }

    return JavaFormatterOptions.Style.GOOGLE;
  }
}
