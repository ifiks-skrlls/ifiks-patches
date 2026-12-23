package app.ifiks.patches.hdsmth

import app.morphe.patcher.patch.ApkFileType
import app.morphe.patcher.patch.AppTarget
import app.morphe.patcher.patch.Compatibility
import app.morphe.patcher.patch.document
import app.morphe.patcher.patch.patch
import org.w3c.dom.Element

private const val PACKAGE_NAME = "com.colure.app.privacygallery"
private const val VERSION_NAME = "11.6.0"
private const val VERSION_CODE = 10049
private const val ANDROID_NS = "http://schemas.android.com/apk/res/android"
private const val TEST_LABEL = "HD SMTH (ifiks test)"
private const val FOLDER_ACTIVITY = "$PACKAGE_NAME.FolderListActivity_"

// A small, opt-in resource-only smoke test. No code or data handling is changed.
@Suppress("unused")
val testLabelPatch = patch(
    name = "Test app label",
    description = "Changes the app and folder activity labels for a visual patching test. Does not remove ads or filter folders. Español: Cambia las etiquetas de la app y de la carpeta para una prueba visual. No elimina anuncios ni filtra carpetas.",
    default = false
) {
    compatibleWith(
        Compatibility(
            name = "HD SMTH",
            packageName = PACKAGE_NAME,
            apkFileType = ApkFileType.APK,
            targets = listOf(AppTarget(version = VERSION_NAME, isExperimental = true))
        )
    )

    execute {
        document("AndroidManifest.xml").use { manifest ->
            val root = manifest.documentElement
            require(root.getAttribute("package") == PACKAGE_NAME) { "Unexpected APK package" }
            require(root.getAttributeNS(ANDROID_NS, "versionName") == VERSION_NAME) { "Unexpected APK version" }
            val rawCode = root.getAttributeNS(ANDROID_NS, "versionCode")
            val code = if (rawCode.startsWith("0x", ignoreCase = true)) {
                rawCode.substring(2).toIntOrNull(16)
            } else rawCode.toIntOrNull()
            require(code == VERSION_CODE) { "Unexpected APK version code: $rawCode" }

            val applications = root.getElementsByTagName("application")
            require(applications.length == 1) { "Expected exactly one application element" }
            val application = applications.item(0) as Element
            val activities = application.getElementsByTagName("activity")
            val matches = (0 until activities.length).map { activities.item(it) as Element }
                .filter {
                    val name = it.getAttributeNS(ANDROID_NS, "name")
                    name == FOLDER_ACTIVITY || name == ".FolderListActivity_"
                }
            require(matches.size == 1) { "Expected exactly one folder activity" }

            application.setAttributeNS(ANDROID_NS, "android:label", TEST_LABEL)
            matches.single().setAttributeNS(ANDROID_NS, "android:label", TEST_LABEL)
        }
    }
}
