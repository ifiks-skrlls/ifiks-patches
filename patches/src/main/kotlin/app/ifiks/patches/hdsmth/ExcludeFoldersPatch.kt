package app.ifiks.patches.hdsmth

import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.patch.ApkFileType
import app.morphe.patcher.patch.AppTarget
import app.morphe.patcher.patch.Compatibility
import app.morphe.patcher.patch.booleanOption
import app.morphe.patcher.patch.intOption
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
    return paths.map { input ->
        require(input.startsWith('/') && input.none { it.isISOControl() }) { "Use absolute Android paths without control characters" }
        val path = input.split('/').filter { it.isNotEmpty() }.joinToString("/", prefix = "/")
        require(path != "/" && path.split('/').none { it == "." || it == ".." }) { "Root and relative path segments are not supported" }
        val alias = primaryStorageAliases.firstOrNull { path == it || path.startsWith("$it/") }
        if (alias == null) path else "/storage/emulated/0" + path.removePrefix(alias)
    }.distinct().sorted()
}

// Emit a quoted Smali string; user text can never introduce instructions or labels.
private fun smaliString(value: String): String = buildString {
    append('"')
    for (c in value) when (c) {
        '\n' -> append("\\n")
        '\\' -> append("\\\\")
        '"' -> append("\\\"")
        in ' '..'~' -> append(c)
        else -> append("\\u").append(c.code.toString(16).padStart(4, '0'))
    }
    append('"')
}

private const val EXT = "Lapp/ifiks/patches/extension/FolderExclusions;"

// The seed is the path list plus "#sizes=min,max" (MB) and "#counts=min,max" lines. The app reads
// the limits from it. Counts are applied in hiddenByCount(Folder.fileCount) and sizes in
// hiddenBySize(Folder); both come from the same loader pass.
private fun folderFilterInstructions(
    paths: List<String>,
    recursive: Boolean,
    minFiles: Int,
    maxFiles: Int,
    minSizeMb: Int,
    maxSizeMb: Int,
): String {
    val seed = paths.joinToString("\n") + "\n#sizes=$minSizeMb,$maxSizeMb" + "\n#counts=$minFiles,$maxFiles"
    return """
    if-eqz v3, :ifiks_done
    const-string/jumbo v6, ${smaliString(seed)}
    const/4 v7, ${if (recursive) "0x1" else "0x0"}
    invoke-static {v8, v6, v7}, $EXT->snapshot(Landroid/content/Context;Ljava/lang/String;Z)Ljava/util/Set;
    move-result-object v6
    invoke-virtual {v3}, Ljava/util/ArrayList;->iterator()Ljava/util/Iterator;
    move-result-object v4
    :ifiks_next
    invoke-interface {v4}, Ljava/util/Iterator;->hasNext()Z
    move-result v7
    if-eqz v7, :ifiks_done
    invoke-interface {v4}, Ljava/util/Iterator;->next()Ljava/lang/Object;
    move-result-object v5
    instance-of v7, v5, $FOLDER_TYPE
    if-eqz v7, :ifiks_next
    check-cast v5, $FOLDER_TYPE
    iget-boolean v7, v5, $FOLDER_TYPE->visible:Z
    if-eqz v7, :ifiks_next
    iget v7, v5, $FOLDER_TYPE->fileCount:I
    invoke-static {v7}, $EXT->hiddenByCount(I)Z
    move-result v7
    if-nez v7, :ifiks_remove
    invoke-static {v5}, $EXT->hiddenBySize(Ljava/lang/Object;)Z
    move-result v7
    if-nez v7, :ifiks_remove
    invoke-virtual {v5}, $FOLDER_TYPE->getFolderPath()Ljava/lang/String;
    move-result-object v5
    if-eqz v5, :ifiks_next
    invoke-static {v6, v5}, $EXT->matches(Ljava/util/Set;Ljava/lang/String;)Z
    move-result v7
    if-eqz v7, :ifiks_next
    :ifiks_remove
    invoke-interface {v4}, Ljava/util/Iterator;->remove()V
    goto :ifiks_next
    :ifiks_done
    nop
""".trimIndent()
}

@Suppress("unused")
val excludeFoldersPatch = patch(
    name = "Exclude folders",
    description = "Exclude visible folders by long press; restore from the Excluded folders menu. Optional initial paths, file count and size limits in Morphe; adjust the file count and size limits in the app (size in MB or GB). Size uses the indexed media, not the physical folder size. Does not move or delete files. Recents may still show media. Experimental. Español: Excluye carpetas visibles con una pulsación larga; se restauran desde el menú de carpetas excluidas. Rutas iniciales, límites de archivos y de tamaño opcionales en Morphe; los límites de archivos y tamaño se ajustan en la app (tamaño en MB o GB). El tamaño usa los medios indexados, no el tamaño físico de la carpeta. No mueve ni elimina archivos. Recientes puede seguir mostrando medios. Experimental.",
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

    extendWith("extensions/extension.mpe")

    val pathsText by stringOption(
        key = "excludedPaths",
        default = "",
        title = "Excluded folder paths",
        description = "Optional initial import: absolute Android paths separated by semicolons or newlines. Leave blank to manage exclusions entirely in the app. Existing exclusions are kept; a restored path is not reimported unless the initial configuration changes. Español: Importación inicial opcional: rutas absolutas de Android separadas por punto y coma o saltos de línea. Déjalo vacío para administrar las exclusiones solo desde la app. Las exclusiones existentes se conservan; una ruta restaurada no se vuelve a importar salvo que cambie la configuración inicial."
    )
    val minFilesPerFolder by intOption(
        key = "minFilesPerFolder",
        default = 0,
        title = "Hide folders with fewer files than",
        description = "Initial value only: hide visible folders with fewer media files than this. 0 = off. Range 0-32767. Change it later in the app under Filtro por archivos (ifiks). Español: Valor inicial: oculta carpetas visibles con menos archivos multimedia que este número. 0 = desactivado. Rango 0-32767. Cámbialo luego en la app, en Filtro por archivos (ifiks)."
    )
    val maxFilesPerFolder by intOption(
        key = "maxFilesPerFolder",
        default = 0,
        title = "Hide folders with more files than",
        description = "Initial value only: hide visible folders with more media files than this. 0 = off. Range 0-32767. Change it later in the app under Filtro por archivos (ifiks). Español: Valor inicial: oculta carpetas visibles con más archivos multimedia que este número. 0 = desactivado. Rango 0-32767. Cámbialo luego en la app, en Filtro por archivos (ifiks)."
    )
    val minSizePerFolderMb by intOption(
        key = "minSizePerFolderMb",
        default = 0,
        title = "Hide folders with less media than (MB)",
        description = "Initial value only: hide visible folders whose indexed media adds up to less than this many MB (decimal: 1 MB = 1,000,000 bytes). 0 = off. Range 0-10000000. Change it later in the app under Filtro por tamaño (ifiks). Español: Valor inicial: oculta carpetas visibles cuyos medios indexados suman menos que estos MB (decimal: 1 MB = 1.000.000 bytes). 0 = desactivado. Rango 0-10000000. Cámbialo luego en la app, en Filtro por tamaño (ifiks)."
    )
    val maxSizePerFolderMb by intOption(
        key = "maxSizePerFolderMb",
        default = 0,
        title = "Hide folders with more media than (MB)",
        description = "Initial value only: hide visible folders whose indexed media adds up to more than this many MB (decimal: 1 MB = 1,000,000 bytes). 0 = off. Range 0-10000000. Change it later in the app under Filtro por tamaño (ifiks). Español: Valor inicial: oculta carpetas visibles cuyos medios indexados suman más que estos MB (decimal: 1 MB = 1.000.000 bytes). 0 = desactivado. Rango 0-10000000. Cámbialo luego en la app, en Filtro por tamaño (ifiks)."
    )
    val includeSubfolders by booleanOption(
        key = "includeSubfolders",
        default = true,
        title = "Include subfolders",
        description = "Default for the initial paths above. Each exclusion can then be changed in the app (with or without subfolders). Español: Valor predeterminado para las rutas iniciales de arriba. Luego, cada exclusión se puede cambiar en la app (con o sin subcarpetas)."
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
        val minFiles = minFilesPerFolder ?: 0
        val maxFiles = maxFilesPerFolder ?: 0
        require(minFiles in 0..32767 && maxFiles in 0..32767) { "File count limits: use 0 (off) to 32767" }
        require(minFiles == 0 || maxFiles == 0 || minFiles <= maxFiles) { "File count minimum cannot be greater than maximum" }
        val minSizeMb = minSizePerFolderMb ?: 0
        val maxSizeMb = maxSizePerFolderMb ?: 0
        require(minSizeMb in 0..10_000_000 && maxSizeMb in 0..10_000_000) { "Size limits: use 0 (off) to 10000000 MB" }
        require(minSizeMb == 0 || maxSizeMb == 0 || minSizeMb <= maxSizeMb) { "Size minimum cannot be greater than maximum" }
        run {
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
            require(folder.fields.any { it.name == "fileCount" && it.type == "I" && (it.accessFlags and 1) != 0 })
            // Size filter reads these by reflection in the extension; the names are checked here.
            require(folder.fields.any { it.name == "mediaFiles" && (it.accessFlags and 8) == 0 })
            require(mutableClassDefBy("Lcom/colure/app/privacygallery/model/MediaFile;").fields.any {
                it.name == "fileSize" && it.type == "J" && (it.accessFlags and 8) == 0
            })
            val longClick = mutableClassDefBy("Lqg0;").methods.single { method ->
                method.name == "onLongClick" && method.parameterTypes.map { it.toString() } == listOf("Landroid/view/View;") &&
                    method.returnType == "Z" && method.implementation?.instructions?.any { instruction ->
                        ((instruction as? ReferenceInstruction)?.reference as? StringReference)?.string == "showFolderContextMenu: folder="
                    } == true
            }
            val longImpl = requireNotNull(longClick.implementation)
            val longInstructions = longImpl.instructions
            fun isCall(index: Int, owner: String, name: String, registers: List<Int>): Boolean {
                val ins = longInstructions[index]
                val ref = (ins as? ReferenceInstruction)?.reference as? MethodReference ?: return false
                val reg = ins as? FiveRegisterInstruction ?: return false
                return ref.definingClass == owner && ref.name == name &&
                    reg.registerCount == registers.size &&
                    listOf(reg.registerC, reg.registerD, reg.registerE, reg.registerF, reg.registerG).take(reg.registerCount) == registers
            }
            // Original offsets 00cc/00ce/00d1: construct normal folder menu in v5,
            // then test v0 (Folder). v14 is the Activity; v6-v9 are dead here.
            require(longImpl.registerCount == 16 && longInstructions[97].opcode == Opcode.NEW_INSTANCE &&
                isCall(98, "Ljava/util/ArrayList;", "<init>", listOf(5)) &&
                isCall(99, FOLDER_TYPE, "isInternet", listOf(0))) { "Unexpected folder context menu layout" }
            require(owner.fields.any { it.name == "W" && it.type == "Z" })
            val menu = owner.methods.single { method ->
                method.name == "onCreateOptionsMenu" && method.returnType == "Z" &&
                    method.parameterTypes.map { it.toString() } == listOf("Landroid/view/Menu;")
            }
            require(menu.implementation?.registerCount == 6) { "Unexpected options menu layout" }
            require(mutableClassDefBy("Lfn3;").methods.any { it.name == "<init>" &&
                it.parameterTypes.map { type -> type.toString() } == listOf("Lab3;", "Ljava/lang/String;", "Ljava/lang/Runnable;") })
            require(mutableClassDefBy("Le11;").fields.any { it.name == "bg" && it.type == "Le11;" })
            require(mutableClassDefBy("Lcom/colure/app/privacygallery/FolderListActivity_;").methods.any {
                it.name == "j0" && it.returnType == "V" && it.parameterTypes.isEmpty() && (it.accessFlags and 1) != 0
            })

            caller.addInstructions(
                callIndex + 2,
                folderFilterInstructions(paths, includeSubfolders == true, minFiles, maxFiles, minSizeMb, maxSizeMb),
            )
            longClick.addInstructions(99, """
                iget-boolean v7, v14, Lvr2;->W:Z
                if-eqz v7, :ifiks_original_menu
                iget-boolean v7, v0, $FOLDER_TYPE->visible:Z
                if-eqz v7, :ifiks_original_menu
                invoke-virtual {v0}, $FOLDER_TYPE->getFolderPath()Ljava/lang/String;
                move-result-object v6
                invoke-static {v14, v6}, $EXT->exclusionAction(Landroid/app/Activity;Ljava/lang/String;)Ljava/lang/Runnable;
                move-result-object v6
                if-eqz v6, :ifiks_original_menu
                sget-object v8, Le11;->bg:Le11;
                invoke-static {v14}, $EXT->excludeLabel(Landroid/content/Context;)Ljava/lang/String;
                move-result-object v9
                new-instance v7, Lfn3;
                invoke-direct {v7, v8, v9, v6}, Lfn3;-><init>(Lab3;Ljava/lang/String;Ljava/lang/Runnable;)V
                invoke-virtual {v5, v7}, Ljava/util/ArrayList;->add(Ljava/lang/Object;)Z
                :ifiks_original_menu
                nop
            """.trimIndent())
            menu.addInstructions(0, "invoke-static {p0, p1}, $EXT->addManagementMenu(Landroid/app/Activity;Landroid/view/Menu;)V")
        }
    }
}
