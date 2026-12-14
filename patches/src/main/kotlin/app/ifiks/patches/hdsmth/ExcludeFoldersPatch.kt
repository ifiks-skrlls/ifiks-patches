package app.ifiks.patches.hdsmth

import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.patch.ApkFileType
import app.morphe.patcher.patch.AppTarget
import app.morphe.patcher.patch.Compatibility
import app.morphe.patcher.patch.booleanOption
import app.morphe.patcher.patch.document
import app.morphe.patcher.patch.mutableClassDefBy
import app.morphe.patcher.patch.patch
import app.morphe.patcher.patch.stringOption
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.instruction.FiveRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.iface.reference.StringReference

private const val FOLDER_TYPE = "Lcom/colure/app/privacygallery/model/Folder;"
private val primaryStorageAliases = listOf("/storage/emulated/0", "/sdcard", "/storage/self/primary", "/mnt/sdcard")

// One path per line or separated by semicolons. Do not interpret regex or shell syntax.
private fun excludedPaths(raw: String): List<String> {
    require(raw.length <= 8192) { "Excluded paths: maximum 8192 characters" }
    val paths = raw.split(';', '\n').map { it.trim() }.filter { it.isNotEmpty() }
    require(paths.size <= 32) { "Excluded paths: maximum 32 entries" }
    return paths.flatMap { input ->
        require(input.startsWith('/') && input.none { it.isISOControl() }) { "Use absolute Android paths without control characters" }
        val path = input.split('/').filter { it.isNotEmpty() }.joinToString("/", prefix = "/")
        require(path != "/" && path.split('/').none { it == "." || it == ".." }) { "Root and relative path segments are not supported" }
        val alias = primaryStorageAliases.firstOrNull { path == it || path.startsWith("$it/") }
        if (alias == null) listOf(path) else primaryStorageAliases.map { it + path.removePrefix(alias) }
    }.distinct()
}

// Emit a quoted Smali string; user text can never introduce instructions or labels.
private fun smaliString(value: String): String = buildString {
    append('"')
    for (c in value) when (c) {
        '\\' -> append("\\\\")
        '"' -> append("\\\"")
        in ' '..'~' -> append(c)
        else -> append("\\u").append(c.code.toString(16).padStart(4, '0'))
    }
    append('"')
}

private fun folderFilterInstructions(paths: List<String>, recursive: Boolean): String = buildString {
    appendLine("if-eqz v3, :ifiks_done")
    appendLine("invoke-virtual {v3}, Ljava/util/ArrayList;->iterator()Ljava/util/Iterator;")
    appendLine("move-result-object v4")
    appendLine(":ifiks_next")
    appendLine("invoke-interface {v4}, Ljava/util/Iterator;->hasNext()Z")
    appendLine("move-result v7")
    appendLine("if-eqz v7, :ifiks_done")
    appendLine("invoke-interface {v4}, Ljava/util/Iterator;->next()Ljava/lang/Object;")
    appendLine("move-result-object v5")
    appendLine("instance-of v7, v5, $FOLDER_TYPE")
    appendLine("if-eqz v7, :ifiks_next")
    appendLine("check-cast v5, $FOLDER_TYPE")
    appendLine("iget-boolean v7, v5, $FOLDER_TYPE->visible:Z")
    appendLine("if-eqz v7, :ifiks_next")
    appendLine("invoke-virtual {v5}, $FOLDER_TYPE->getFolderPath()Ljava/lang/String;")
    appendLine("move-result-object v5")
    appendLine("if-eqz v5, :ifiks_next")
    for (path in paths) {
        appendLine("const-string/jumbo v6, ${smaliString(path)}")
        appendLine("invoke-virtual {v5, v6}, Ljava/lang/String;->equals(Ljava/lang/Object;)Z")
        appendLine("move-result v7")
        appendLine("if-nez v7, :ifiks_remove")
        if (recursive) {
            // Slash boundary prevents /Pictures/Temp from matching /Pictures/Template.
            appendLine("const-string/jumbo v6, ${smaliString("$path/")}")
            appendLine("invoke-virtual {v5, v6}, Ljava/lang/String;->startsWith(Ljava/lang/String;)Z")
            appendLine("move-result v7")
            appendLine("if-nez v7, :ifiks_remove")
        }
    }
    appendLine("goto/32 :ifiks_next")
    appendLine(":ifiks_remove")
    appendLine("invoke-interface {v4}, Ljava/util/Iterator;->remove()V")
    appendLine("goto/32 :ifiks_next")
    appendLine(":ifiks_done")
    // Internal branch target, followed by the original null check and gallery processing.
    appendLine("nop")
}

@Suppress("unused")
val excludeFoldersPatch = patch(
    name = "Exclude folders",
    description = "Filters the visible folder list by absolute path. Does not hide, move or delete files. Recents and other views may still show media. Experimental.",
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

    val pathsText by stringOption(
        key = "excludedPaths",
        default = "",
        title = "Excluded folder paths",
        description = "Absolute Android paths separated by semicolons (or newlines). Example: /storage/emulated/0/Download; /storage/emulated/0/Pictures/Temp. Empty means no exclusions."
    )
    val includeSubfolders by booleanOption(
        key = "includeSubfolders",
        default = true,
        title = "Include subfolders",
        description = "Also exclude descendant folders. Turn off to exclude only exact paths."
    )

    execute {
        document("AndroidManifest.xml").use { manifest ->
            val root = manifest.documentElement
            val ns = "http://schemas.android.com/apk/res/android"
            val raw = root.getAttributeNS(ns, "versionCode")
            val code = if (raw.startsWith("0x", ignoreCase = true)) raw.substring(2).toIntOrNull(16) else raw.toIntOrNull()
            require(root.getAttribute("package") == "com.colure.app.privacygallery" &&
                root.getAttributeNS(ns, "versionName") == "11.6.0" && code == 10049) {
                "Exclude folders supports only HD SMTH 11.6.0 (10049)"
            }
        }
        val paths = excludedPaths(pathsText.orEmpty())
        if (paths.isNotEmpty()) {
            val owner = mutableClassDefBy("Lvr2;")
            val loader = owner.methods.single { method ->
                method.name == "m0" && method.returnType == "Ljava/util/ArrayList;" &&
                    method.parameterTypes.isEmpty() && (method.accessFlags and 8) == 0 &&
                    method.implementation?.instructions?.any { instruction ->
                        ((instruction as? ReferenceInstruction)?.reference as? StringReference)?.string == "loadVisibleFolders"
                    } == true
            }
            require(loader.implementation != null)
            val caller = owner.methods.single { method ->
                method.name == "k0" && method.returnType == "V" && method.parameterTypes.isEmpty() &&
                    (method.accessFlags and 8) == 0 && method.implementation?.instructions?.any { instruction ->
                        ((instruction as? ReferenceInstruction)?.reference as? StringReference)?.string == "loadFolders "
                    } == true
            }
            val impl = requireNotNull(caller.implementation)
            require(impl.registerCount == 9) { "Unexpected folder loader register layout" }
            val instructions = impl.instructions
            val callIndex = instructions.indices.single { index ->
                val instruction = instructions[index]
                val ref = (instruction as? ReferenceInstruction)?.reference as? MethodReference
                instruction.opcode == Opcode.INVOKE_VIRTUAL && ref?.definingClass == "Lvr2;" &&
                    ref.name == "m0" && ref.parameterTypes.isEmpty() && ref.returnType == "Ljava/util/ArrayList;"
            }
            // Verified against original DEX: k0 instruction 35 invokes m0 using p0=v8,
            // instruction 36 stores result in v3, 37 null-checks v3. v4-v7 are dead here.
            // v0-v3 and v8 are preserved. The private-folder l0 branch never reaches this hook.
            require(callIndex == 35 && (instructions[callIndex] as FiveRegisterInstruction).let {
                it.registerCount == 1 && it.registerC == 8
            }) { "Unexpected visible folder call site" }
            val result = instructions[callIndex + 1]
            val next = instructions[callIndex + 2]
            require(result.opcode == Opcode.MOVE_RESULT_OBJECT && (result as OneRegisterInstruction).registerA == 3 &&
                next.opcode == Opcode.IF_EQZ && (next as OneRegisterInstruction).registerA == 3) {
                "Unexpected visible folder result layout"
            }
            val folder = mutableClassDefBy(FOLDER_TYPE)
            require(folder.methods.any { it.name == "getFolderPath" && it.parameterTypes.isEmpty() && it.returnType == "Ljava/lang/String;" })
            require(folder.fields.any { it.name == "visible" && it.type == "Z" && (it.accessFlags and 1) != 0 })
            caller.addInstructions(callIndex + 2, folderFilterInstructions(paths, includeSubfolders == true))
        }
    }
}
