package com.pianoreflex.trainer

import org.robolectric.internal.ShadowProvider
import org.robolectric.res.android.Registries
import org.robolectric.util.ReflectionHelpers.getField

/**
 * Frees the themes a test has made once it is over. A device frees a theme along with the views it was made for;
 * Robolectric keeps every one for as long as the process runs. The main screen alone makes some seventy of them, at
 * half a megabyte each, so a few of the larger test classes in one process filled its two gigabytes.
 *
 * Robolectric finds this through the file in META-INF/services among the tests' resources, and calls [reset] after
 * every test.
 */
class ThemesFreed : ShadowProvider {
  // Not the registry's own clear(), which numbers the themes from one again: an old theme that is only then
  // collected gives its number back, and would take with it the one that has it now.
  override fun reset() = Registries.NATIVE_THEME9_REGISTRY.let { themes ->
    synchronized(themes) { getField<MutableMap<Long, *>>(themes, "nativeObjToIdMap").clear() }
  }

  override fun getProvidedPackageNames() = emptyArray<String>()

  override fun getShadows(): Collection<Map.Entry<String, String>> = emptyList()
}
