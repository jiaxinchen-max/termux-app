package com.itsaky.androidide.preferences.internal
import com.termux.ide.java.MissingMethodSettings
object EditorPreferences {
 val tabSize:Int get()=MissingMethodSettings.width()
 val useSoftTab:Boolean get()=MissingMethodSettings.softTabs()
}
