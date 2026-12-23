package app.ifiks.patches.hdsmth

import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.patch.ApkFileType
import app.morphe.patcher.patch.AppTarget
import app.morphe.patcher.patch.Compatibility
import app.morphe.patcher.patch.document
import app.morphe.patcher.patch.mutableClassDefBy
import app.morphe.patcher.patch.patch
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.reference.StringReference

@Suppress("unused")
val removeAdsPatch = patch(
    name = "Remove ads",
    description = "Blocks the identified banner and fullscreen interstitial ad paths in HD SMTH 11.6.0. Experimental; does not change premium status. Español: Bloquea las rutas identificadas de anuncios de banner y de pantalla completa en HD SMTH 11.6.0. Experimental; no cambia el estado premium.",
    default = false
) {
    compatibleWith(
        Compatibility(
            name = "HD SMTH",
            packageName = "com.colure.app.privacygallery",
            apkFileType = ApkFileType.APK,
            targets = listOf(AppTarget(version = "11.6.0", isExperimental = true))
        )
    )

    execute {
        // Exact-build guard: the class names and banner resource ID are obfuscated/version-specific.
        document("AndroidManifest.xml").use { manifest ->
            val root = manifest.documentElement
            val ns = "http://schemas.android.com/apk/res/android"
            val raw = root.getAttributeNS(ns, "versionCode")
            val code = if (raw.startsWith("0x", ignoreCase = true)) raw.substring(2).toIntOrNull(16) else raw.toIntOrNull()
            require(root.getAttribute("package") == "com.colure.app.privacygallery" &&
                root.getAttributeNS(ns, "versionName") == "11.6.0" && code == 10049) {
                "Remove ads supports only HD SMTH 11.6.0 (10049)"
            }
        }

        // Resolve all three methods before modifying any of them.
        // Each match requires the exact signature and a distinctive original string.
        fun target(owner: String, methodName: String, parameters: List<String>, marker: String, static: Boolean) =
            mutableClassDefBy(owner).methods.single { method ->
                method.name == methodName && method.returnType == "V" &&
                    method.parameterTypes.map { it.toString() } == parameters &&
                    ((method.accessFlags and 0x8) != 0) == static &&
                    method.implementation?.instructions?.any { instruction ->
                        ((instruction as? ReferenceInstruction)?.reference as? StringReference)?.string == marker
                    } == true
            }

        val prepare = target("Luk3;", "b", emptyList(), "prepare interstitialAd failed.", false)
        val show = target("Luk3;", "c", listOf("Ljava/lang/String;"), "loaded, show the fullscreen ads.", false)
        val banner = target("Lad3;", "v0", listOf("Lli5;", "Ljava/lang/String;"),
            "ca-app-pub-2385275186773174/5931570049", true)

        require(banner.implementation!!.registerCount >= 4) { "Unexpected banner register layout" }

        prepare.addInstructions(0, "return-void")
        show.addInstructions(0, "return-void")

        // The original banner loader finds the container with this same resource ID.
        // Hide only that view (GONE = 8), then skip creation and ad requests.
        // p0 is the original Activity parameter; move-object/from16 handles a high register number.
        banner.addInstructions(0, """
            move-object/from16 v0, p0
            const v1, 0x7f0a004e
            invoke-virtual {v0, v1}, Landroid/app/Activity;->findViewById(I)Landroid/view/View;
            move-result-object v0
            if-eqz v0, :ifiks_no_banner
            const/16 v1, 0x8
            invoke-virtual {v0, v1}, Landroid/view/View;->setVisibility(I)V
            :ifiks_no_banner
            return-void
        """.trimIndent())
    }
}
