package com.shipofagony.klippshell4creality

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.net.Uri
import android.util.Base64
import android.util.Log
import android.util.LruCache
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.sqrt

class PrinterInfoHelper(
    private val scope: CoroutineScope,
    private val appContext: Context? = null
) {

    data class CfsSlotInfo(
        val slotId: String,
        val displayLabel: String,
        val colorHex: String,
        val colorKey: String = "",
        val material: String,
        val remainPercent: Int,
        val isLoaded: Boolean
    )

    data class CfsBoxInfo(
        val boxId: String,
        val boxNumber: Int,
        val temperature: String,
        val humidity: String,
        val activeSlotLabel: String,
        val slots: List<CfsSlotInfo>
    )

    data class SpoolHolderInfo(
        val colorHex: String,
        val colorKey: String = "",
        val material: String,
        val isEmpty: Boolean
    )

    data class LocalPrintFile(
        val path: String,
        val displayName: String,
        val modified: Double,
        val sizeBytes: Long,
        val thumbnailUrl: String = "",
        val thumbnailBitmap: Bitmap? = null
    )

    data class PrinterLiveInfo(
        val isOnline: Boolean,
        val activePort: Int = 4408,
        val firmwareVersion: String = "",
        val printState: String = "",
        val extruderTemp: Double = 0.0,
        val extruderTarget: Double = 0.0,
        val bedTemp: Double = 0.0,
        val bedTarget: Double = 0.0,
        val cfsBoxes: List<CfsBoxInfo> = emptyList(),
        val spoolHolder: SpoolHolderInfo? = null,
        val recentFiles: List<LocalPrintFile> = emptyList()
    )

    data class WidgetFilamentItem(
        val colorHex: String,
        val material: String,
        val isLoaded: Boolean = true,
        val isSpoolHolder: Boolean = false
    )

    data class WidgetLiveSummary(
        val isOnline: Boolean = false,
        val activePort: Int = 4408,
        val state: String = "",
        val filename: String = "",
        val progressPercent: Int = 0,
        val hasCfs: Boolean = false,
        val loadedFilaments: List<WidgetFilamentItem> = emptyList()
    )

    private data class SameMaterialMaps(
        val slotToMaterial: Map<String, String>,
        val typeIdToMaterial: Map<String, String>
    )

    private data class ColorReference(
        val key: String,
        val r: Int,
        val g: Int,
        val b: Int
    )

    companion object {
        private const val TAG = "KlippShellInfo"
        private const val ASSET_DB_FILENAME = "material_database.json"
        private const val LOCAL_DB_PREFIX = "material_db_"
        private const val THUMB_CACHE_MAX_KB = 4096

        private val remoteDbCacheByIp = ConcurrentHashMap<String, Map<String, String>>()
        private val remoteDbHashByIp = ConcurrentHashMap<String, String>()

        private val thumbnailLruCache = object : LruCache<String, Bitmap>(THUMB_CACHE_MAX_KB) {
            override fun sizeOf(key: String, value: Bitmap): Int {
                return (value.byteCount / 1024).coerceAtLeast(1)
            }
        }

        @Volatile
        private var assetBaseDbCache: Map<String, String>? = null

        private val colorReferences = listOf(
            ColorReference("black", 20, 20, 20),
            ColorReference("white", 245, 245, 245),
            ColorReference("gray", 130, 130, 130),
            ColorReference("silver", 192, 192, 192),
            ColorReference("red", 210, 35, 35),
            ColorReference("dark_red", 130, 20, 20),
            ColorReference("orange", 240, 125, 25),
            ColorReference("yellow", 245, 220, 40),
            ColorReference("gold", 205, 165, 50),
            ColorReference("green", 40, 165, 65),
            ColorReference("light_green", 130, 215, 75),
            ColorReference("dark_green", 20, 95, 45),
            ColorReference("cyan", 45, 195, 195),
            ColorReference("blue", 35, 105, 220),
            ColorReference("light_blue", 105, 185, 245),
            ColorReference("dark_blue", 25, 45, 125),
            ColorReference("purple", 135, 55, 185),
            ColorReference("pink", 235, 95, 165),
            ColorReference("brown", 125, 75, 40),
            ColorReference("beige", 220, 195, 155)
        )
    }

    private fun isInvalidValue(raw: String?): Boolean {
        val v = raw?.trim().orEmpty()
        return v.isEmpty() ||
                v == "-1" ||
                v == "--" ||
                v.equals("None", ignoreCase = true) ||
                v.equals("null", ignoreCase = true) ||
                v.equals("unknown", ignoreCase = true) ||
                v.equals("disconnect", ignoreCase = true) ||
                v.equals("offline", ignoreCase = true) ||
                v.equals("empty", ignoreCase = true)
    }

    private fun cleanSensorText(raw: String?): String {
        val v = raw?.trim().orEmpty()
        return if (isInvalidValue(v)) "" else v
    }

    private fun buildCandidatePorts(savedPort: String): List<Int> {
        val parsed = savedPort.trim().toIntOrNull()
        return buildList {
            if (parsed != null && parsed > 0) add(parsed)
            add(4408)
            add(7125)
        }.distinct()
    }

    private fun httpGet(urlString: String, connectTimeoutMs: Int = 2500, readTimeoutMs: Int = 4000): String? {
        var conn: HttpURLConnection? = null
        return try {
            conn = (URL(urlString).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = connectTimeoutMs
                readTimeout = readTimeoutMs
                useCaches = false
            }
            if (conn.responseCode == 200) {
                conn.inputStream.bufferedReader().use { it.readText() }
            } else {
                null
            }
        } catch (_: Exception) {
            null
        } finally {
            conn?.disconnect()
        }
    }

    private fun httpGetRangeBytes(urlString: String, maxBytes: Int = 131072, timeoutMs: Int = 3000): ByteArray? {
        var conn: HttpURLConnection? = null
        return try {
            conn = (URL(urlString).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = timeoutMs
                readTimeout = timeoutMs
                useCaches = false
                setRequestProperty("Range", "bytes=0-${maxBytes - 1}")
            }
            val code = conn.responseCode
            if (code == 206 || code == 200) {
                val out = ByteArrayOutputStream()
                val buffer = ByteArray(8192)
                var totalRead = 0
                conn.inputStream.use { input ->
                    while (totalRead < maxBytes) {
                        val toRead = minOf(buffer.size, maxBytes - totalRead)
                        val n = input.read(buffer, 0, toRead)
                        if (n <= 0) break
                        out.write(buffer, 0, n)
                        totalRead += n
                    }
                }
                out.toByteArray()
            } else {
                null
            }
        } catch (_: Exception) {
            null
        } finally {
            conn?.disconnect()
        }
    }

    private fun sha256(text: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(text.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }
    }

    private fun localDbFileForIp(ip: String): File? {
        val ctx = appContext ?: return null
        val safeIp = ip.replace(Regex("[^0-9A-Za-z._-]"), "_")
        return File(ctx.filesDir, "$LOCAL_DB_PREFIX$safeIp.json")
    }

    private fun registerDbEntry(target: MutableMap<String, String>, rawId: String, rawLabel: String) {
        val id = rawId.trim()
        val label = rawLabel.trim()
        if (id.isEmpty() || isInvalidValue(label)) return
        target[id] = label
        if (id.length == 5) {
            target.putIfAbsent("0$id", label)
            target.putIfAbsent("1$id", label)
        }
    }

    private fun parseMaterialJsonObject(obj: JSONObject, target: MutableMap<String, String>) {
        val base = obj.optJSONObject("base") ?: obj
        val id = base.optString("id", "").trim()
            .ifEmpty { base.optString("material_id", "").trim() }
            .ifEmpty { base.optString("materialId", "").trim() }
        val name = base.optString("name", "").trim()
            .ifEmpty { base.optString("material_name", "").trim() }
            .ifEmpty { base.optString("materialName", "").trim() }
        val type = base.optString("meterialType", "").trim()
            .ifEmpty { base.optString("materialType", "").trim() }
            .ifEmpty { base.optString("material_type", "").trim() }
            .ifEmpty { base.optString("type", "").trim() }

        val display = when {
            name.isNotEmpty() && !name.startsWith("Generic ", ignoreCase = true) -> name
            type.isNotEmpty() -> type
            else -> name
        }

        if (id.isNotEmpty() && display.isNotEmpty()) {
            registerDbEntry(target, id, display)
        }

        val keys = obj.keys()
        while (keys.hasNext()) {
            val k = keys.next()
            val child = obj.opt(k)
            if (child is String && k.matches(Regex("[0-9A-Za-z_-]{3,16}"))) {
                registerDbEntry(target, k, child)
            } else if (child is JSONObject && k.matches(Regex("[0-9A-Za-z_-]{3,16}"))) {
                val cName = child.optString("name", "").trim()
                    .ifEmpty { child.optString("meterialType", "").trim() }
                    .ifEmpty { child.optString("materialType", "").trim() }
                if (cName.isNotEmpty()) {
                    registerDbEntry(target, k, cName)
                }
            }
        }
    }

    private fun parseMaterialDatabaseJson(rawJson: String): Map<String, String> {
        val map = mutableMapOf<String, String>()
        val trimmed = rawJson.trim()
        if (trimmed.isEmpty()) return map

        try {
            if (trimmed.startsWith("[")) {
                val arr = JSONArray(trimmed)
                for (i in 0 until arr.length()) {
                    arr.optJSONObject(i)?.let { parseMaterialJsonObject(it, map) }
                }
            } else if (trimmed.startsWith("{")) {
                val root = JSONObject(trimmed)
                val listArr = root.optJSONObject("result")?.optJSONArray("list")
                    ?: root.optJSONArray("list")
                    ?: root.optJSONArray("result")
                    ?: root.optJSONArray("materials")
                    ?: root.optJSONArray("data")

                if (listArr != null) {
                    for (i in 0 until listArr.length()) {
                        listArr.optJSONObject(i)?.let { parseMaterialJsonObject(it, map) }
                    }
                } else {
                    parseMaterialJsonObject(root, map)
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "Fehler beim Parsen der Materialdatenbank: ${e.message}")
        }
        return map
    }

    private fun loadAssetBaseDatabase(): Map<String, String> {
        assetBaseDbCache?.let { return it }
        val ctx = appContext ?: return emptyMap()
        val parsed = try {
            ctx.assets.open(ASSET_DB_FILENAME).bufferedReader(Charsets.UTF_8).use { reader ->
                parseMaterialDatabaseJson(reader.readText())
            }
        } catch (e: Exception) {
            Log.w(TAG, "Asset $ASSET_DB_FILENAME konnte nicht geladen werden: ${e.message}")
            emptyMap()
        }
        assetBaseDbCache = parsed
        return parsed
    }

    private fun loadCachedRemoteDatabase(ip: String): Map<String, String> {
        remoteDbCacheByIp[ip]?.let { return it }
        val localFile = localDbFileForIp(ip) ?: return emptyMap()
        if (!localFile.exists()) return emptyMap()
        return try {
            val raw = localFile.readText(Charsets.UTF_8)
            val parsed = parseMaterialDatabaseJson(raw)
            if (parsed.isNotEmpty()) {
                remoteDbCacheByIp[ip] = parsed
                remoteDbHashByIp[ip] = sha256(raw)
            }
            parsed
        } catch (_: Exception) {
            emptyMap()
        }
    }

    private fun syncRemoteMaterialDatabase(ip: String, activePort: Int, forceCheck: Boolean): Map<String, String> {
        val cached = loadCachedRemoteDatabase(ip)
        if (!forceCheck) return cached

        val localHash = remoteDbHashByIp[ip]
        val localFile = localDbFileForIp(ip)

        val candidateUrls = listOf(
            "http://$ip:$activePort/server/files/config/material_database.json",
            "http://$ip/downloads/defData/material_database.json"
        ).distinct()

        for (url in candidateUrls) {
            val remoteRaw = httpGet(url, connectTimeoutMs = 1000, readTimeoutMs = 1500) ?: continue
            val trimmed = remoteRaw.trim()
            if (!trimmed.startsWith("{") && !trimmed.startsWith("[")) continue

            val remoteHash = sha256(trimmed)
            if (remoteHash != localHash) {
                val parsed = parseMaterialDatabaseJson(trimmed)
                if (parsed.isNotEmpty()) {
                    remoteDbCacheByIp[ip] = parsed
                    remoteDbHashByIp[ip] = remoteHash
                    try {
                        localFile?.writeText(trimmed, Charsets.UTF_8)
                    } catch (_: Exception) {
                    }
                    return parsed
                }
            } else {
                return cached
            }
        }
        return cached
    }

    private fun looksLikeMaterialId(value: String): Boolean {
        val v = value.trim()
        return v.matches(Regex("^\\d{4,8}$")) || v.matches(Regex("^[A-Za-z]\\d{4}$"))
    }

    private fun resolveMaterialName(
        rawValue: String,
        sameMaterialMap: Map<String, String>,
        remoteDbMap: Map<String, String>,
        assetDbMap: Map<String, String>
    ): String {
        val cleaned = rawValue.trim()
        if (isInvalidValue(cleaned)) {
            return ""
        }

        if (!looksLikeMaterialId(cleaned)) {
            return cleaned
        }

        val last5 = if (cleaned.length == 6 && (cleaned.startsWith("0") || cleaned.startsWith("1"))) {
            cleaned.substring(1)
        } else {
            cleaned
        }

        sameMaterialMap[cleaned]?.takeIf { it.isNotBlank() && !looksLikeMaterialId(it) }?.let { return it }
        sameMaterialMap[last5]?.takeIf { it.isNotBlank() && !looksLikeMaterialId(it) }?.let { return it }

        remoteDbMap[cleaned]?.takeIf { it.isNotBlank() }?.let { return it }
        remoteDbMap[last5]?.takeIf { it.isNotBlank() }?.let { return it }

        assetDbMap[cleaned]?.takeIf { it.isNotBlank() }?.let { return it }
        assetDbMap[last5]?.takeIf { it.isNotBlank() }?.let { return it }

        return "ID $cleaned"
    }

    private fun normalizeColorHex(rawColor: String): String {
        val cleaned = rawColor.trim().removePrefix("#").removePrefix("0x").removePrefix("0X")
        if (isInvalidValue(cleaned)) {
            return "#888888"
        }
        val sixHex = when {
            cleaned.length == 7 && cleaned.startsWith("0") -> cleaned.substring(1)
            cleaned.length == 8 -> cleaned.takeLast(6)
            cleaned.length == 6 -> cleaned
            cleaned.length > 6 -> cleaned.takeLast(6)
            else -> cleaned.padStart(6, '0')
        }
        return if (sixHex.matches(Regex("[0-9A-Fa-f]{6}"))) "#${sixHex.uppercase()}" else "#888888"
    }

    private fun resolveColorKey(hexColor: String): String {
        return try {
            val colorInt = Color.parseColor(hexColor)
            val r = Color.red(colorInt)
            val g = Color.green(colorInt)
            val b = Color.blue(colorInt)

            var bestKey = ""
            var bestDist = Double.MAX_VALUE
            for (c in colorReferences) {
                val dr = (r - c.r).toDouble()
                val dg = (g - c.g).toDouble()
                val db = (b - c.b).toDouble()
                val dist = sqrt(dr * dr + dg * dg + db * db)
                if (dist < bestDist) {
                    bestDist = dist
                    bestKey = c.key
                }
            }
            bestKey
        } catch (_: Exception) {
            ""
        }
    }

    private fun decodeSmallBitmap(bytes: ByteArray, targetSizePx: Int = 128): Bitmap? {
        return try {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null

            var sampleSize = 1
            while ((bounds.outWidth / sampleSize) > targetSizePx * 2 || (bounds.outHeight / sampleSize) > targetSizePx * 2) {
                sampleSize *= 2
            }

            val opts = BitmapFactory.Options().apply {
                inSampleSize = sampleSize
                inPreferredConfig = Bitmap.Config.RGB_565
            }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
        } catch (_: Exception) {
            null
        }
    }

    private fun extractThumbnailBitmapFromGcodeHeader(headerText: String): Bitmap? {
        val startRegex = Regex("^;\\s*(thumbnail(?:_jpg|_png)?|png|jpg)\\s+begin\\b", RegexOption.IGNORE_CASE)
        val endRegex = Regex("^;\\s*(thumbnail(?:_jpg|_png)?|png|jpg)\\s+end\\b", RegexOption.IGNORE_CASE)

        val blocks = mutableListOf<String>()
        var currentBlock: StringBuilder? = null

        for (rawLine in headerText.lineSequence()) {
            val line = rawLine.trim()
            if (currentBlock == null) {
                if (startRegex.containsMatchIn(line) && !line.contains("qoi", ignoreCase = true)) {
                    currentBlock = StringBuilder()
                }
            } else {
                if (endRegex.containsMatchIn(line)) {
                    if (currentBlock.isNotEmpty()) {
                        blocks.add(currentBlock.toString())
                    }
                    currentBlock = null
                } else if (line.startsWith(";")) {
                    currentBlock.append(line.substring(1).trim())
                } else {
                    currentBlock = null
                }
            }
        }

        if (blocks.isEmpty()) return null

        val decodedCandidates = blocks.mapNotNull { b64 ->
            try {
                val bytes = Base64.decode(b64, Base64.DEFAULT)
                if (bytes.size > 100) bytes else null
            } catch (_: Exception) {
                null
            }
        }
        if (decodedCandidates.isEmpty()) return null

        val preferredBytes = decodedCandidates
            .filter { it.size >= 1500 }
            .minByOrNull { it.size }
            ?: decodedCandidates.maxByOrNull { it.size }
            ?: return null

        return decodeSmallBitmap(preferredBytes)
    }

    private fun fetchThumbnailFromGcodeHeader(
        ip: String,
        portsToTry: List<Int>,
        gcodePath: String,
        modified: Double
    ): Bitmap? {
        val normalized = normalizeGcodePath(gcodePath)
        val cacheKey = "$ip|$normalized|$modified"
        thumbnailLruCache.get(cacheKey)?.takeIf { !it.isRecycled }?.let { return it }

        val encodedPath = encodePathSegments(normalized)

        for (port in portsToTry) {
            val url = "http://$ip:$port/server/files/gcodes/$encodedPath"
            val headerBytes = httpGetRangeBytes(url, maxBytes = 131072, timeoutMs = 3000) ?: continue
            val headerText = String(headerBytes, Charsets.ISO_8859_1)
            val bmp = extractThumbnailBitmapFromGcodeHeader(headerText)
            if (bmp != null) {
                thumbnailLruCache.put(cacheKey, bmp)
                return bmp
            }
        }
        return null
    }

    private fun normalizeGcodePath(rawPath: String): String {
        return rawPath.trim()
            .replace("//", "/")
            .removePrefix("/mnt/UDISK/printer_data/gcodes/")
            .removePrefix("mnt/UDISK/printer_data/gcodes/")
            .removePrefix("/server/files/gcodes/")
            .removePrefix("gcodes/")
            .removePrefix("/")
    }

    private fun encodePathSegments(path: String): String {
        return path.split("/").joinToString("/") { Uri.encode(it) }
    }

    private fun cleanDisplayName(path: String): String {
        return PrinterAssetHelper.cleanPrintObjectName(path)
    }

    private fun extractSameMaterialMaps(boxObj: JSONObject?): SameMaterialMaps {
        val slotToMaterial = mutableMapOf<String, String>()
        val typeIdToMaterial = mutableMapOf<String, String>()

        val sameMaterialArr = boxObj?.optJSONArray("same_material")
        if (sameMaterialArr != null) {
            for (i in 0 until sameMaterialArr.length()) {
                val entry = sameMaterialArr.optJSONArray(i) ?: continue
                val typeId = entry.optString(0, "").trim()
                val slotsArr = entry.optJSONArray(2)
                val matName = entry.optString(3, "").trim()
                if (typeId.isNotEmpty() && !isInvalidValue(matName)) {
                    typeIdToMaterial[typeId] = matName
                }
                if (slotsArr != null && !isInvalidValue(matName)) {
                    for (j in 0 until slotsArr.length()) {
                        val slotName = slotsArr.optString(j, "").trim()
                        if (slotName.isNotEmpty()) {
                            slotToMaterial[slotName] = matName
                        }
                    }
                }
            }
        }
        return SameMaterialMaps(slotToMaterial, typeIdToMaterial)
    }

    private fun extractActiveSlotLabel(boxObj: JSONObject?): String {
        if (boxObj == null) return ""
        val candidates = listOf(
            boxObj.optString("active_slot", ""),
            boxObj.optString("cur_slot", ""),
            boxObj.optString("current_slot", ""),
            boxObj.optString("state", "")
        )
        for (raw in candidates) {
            val v = raw.trim()
            if (v.matches(Regex("^T[1-4][A-D]$", RegexOption.IGNORE_CASE))) {
                return v.uppercase()
            }
        }
        return ""
    }

    private fun parseCrealityCfsBoxes(
        boxObj: JSONObject?,
        sameMaps: SameMaterialMaps,
        remoteDb: Map<String, String>,
        assetDb: Map<String, String>
    ): List<CfsBoxInfo> {
        if (boxObj == null) return emptyList()
        val boxes = mutableListOf<CfsBoxInfo>()
        val activeSlot = extractActiveSlotLabel(boxObj)

        for (boxNum in 1..4) {
            val boxKey = "T$boxNum"
            val tObj = boxObj.optJSONObject(boxKey) ?: continue
            val state = tObj.optString("state", "").trim()
            if (state.equals("disconnect", ignoreCase = true) || state.equals("offline", ignoreCase = true)) {
                continue
            }

            val temp = cleanSensorText(tObj.optString("temperature", ""))
            val hum = cleanSensorText(tObj.optString("dry_and_humidity", ""))
                .ifEmpty { cleanSensorText(tObj.optString("humidity", "")) }

            val colorArr = tObj.optJSONArray("color_value")
            val matArr = tObj.optJSONArray("material_type")
            val remainArr = tObj.optJSONArray("remain_len")

            val slotLetters = listOf("A", "B", "C", "D")
            val slots = mutableListOf<CfsSlotInfo>()
            var loadedCount = 0

            for (idx in 0 until 4) {
                val slotId = "${boxKey}${slotLetters[idx]}"
                val rawColor = colorArr?.optString(idx, "-1") ?: "-1"
                val rawMat = matArr?.optString(idx, "-1") ?: "-1"
                val rawRemain = remainArr?.optInt(idx, -1) ?: -1

                val isEmpty = isInvalidValue(rawMat) && isInvalidValue(rawColor)
                if (!isEmpty) loadedCount++

                val colorHex = if (isEmpty) "#666666" else normalizeColorHex(rawColor)
                val colorKey = if (isEmpty) "" else resolveColorKey(colorHex)

                val directSlotMat = sameMaps.slotToMaterial[slotId].orEmpty()
                val material = if (isEmpty) {
                    ""
                } else if (directSlotMat.isNotBlank()) {
                    resolveMaterialName(directSlotMat, sameMaps.typeIdToMaterial, remoteDb, assetDb)
                } else {
                    resolveMaterialName(rawMat, sameMaps.typeIdToMaterial, remoteDb, assetDb)
                }

                val remainPercent = if (isEmpty || rawRemain < 0) -1 else rawRemain.coerceIn(0, 100)

                slots.add(
                    CfsSlotInfo(
                        slotId = slotId,
                        displayLabel = "${boxNum}${slotLetters[idx]}",
                        colorHex = colorHex,
                        colorKey = colorKey,
                        material = material,
                        remainPercent = remainPercent,
                        isLoaded = !isEmpty
                    )
                )
            }

            val isBoxConnected = temp.isNotEmpty() ||
                    hum.isNotEmpty() ||
                    loadedCount > 0 ||
                    state.equals("connect", ignoreCase = true) ||
                    state.equals("connected", ignoreCase = true) ||
                    state.equals("online", ignoreCase = true)

            if (!isBoxConnected) continue

            val boxActiveLabel = if (activeSlot.startsWith(boxKey)) activeSlot else ""

            boxes.add(
                CfsBoxInfo(
                    boxId = boxKey,
                    boxNumber = boxNum,
                    temperature = temp,
                    humidity = hum,
                    activeSlotLabel = boxActiveLabel,
                    slots = slots
                )
            )
        }
        return boxes
    }

    private fun parseGenericMmuBoxes(
        mmuObj: JSONObject?,
        remoteDb: Map<String, String>,
        assetDb: Map<String, String>
    ): List<CfsBoxInfo> {
        if (mmuObj == null) return emptyList()
        val colorsArr = mmuObj.optJSONArray("gate_color")
        val matsArr = mmuObj.optJSONArray("gate_material")
        val statusArr = mmuObj.optJSONArray("gate_status")
        val count = maxOf(colorsArr?.length() ?: 0, matsArr?.length() ?: 0)
        if (count <= 0) return emptyList()

        val activeGate = mmuObj.optInt("gate", -1)
        val slots = mutableListOf<CfsSlotInfo>()
        for (i in 0 until count) {
            val status = statusArr?.optInt(i, 1) ?: 1
            val rawColor = colorsArr?.optString(i, "") ?: ""
            val rawMat = matsArr?.optString(i, "") ?: ""
            val isEmpty = status == 0 && isInvalidValue(rawMat)

            val colorHex = if (isEmpty) "#666666" else normalizeColorHex(rawColor)
            val colorKey = if (isEmpty) "" else resolveColorKey(colorHex)
            val material = if (isEmpty) {
                ""
            } else {
                resolveMaterialName(rawMat, emptyMap(), remoteDb, assetDb)
            }

            slots.add(
                CfsSlotInfo(
                    slotId = "T$i",
                    displayLabel = "T$i",
                    colorHex = colorHex,
                    colorKey = colorKey,
                    material = material,
                    remainPercent = -1,
                    isLoaded = !isEmpty
                )
            )
        }

        return listOf(
            CfsBoxInfo(
                boxId = "MMU",
                boxNumber = 1,
                temperature = "",
                humidity = "",
                activeSlotLabel = if (activeGate >= 0) "T$activeGate" else "",
                slots = slots
            )
        )
    }

    private fun parseSpoolHolder(
        rackObj: JSONObject?,
        sameMaps: SameMaterialMaps,
        remoteDb: Map<String, String>,
        assetDb: Map<String, String>
    ): SpoolHolderInfo {
        if (rackObj == null) {
            return SpoolHolderInfo(colorHex = "#666666", colorKey = "", material = "", isEmpty = true)
        }

        val v1 = rackObj.optJSONObject("v1") ?: rackObj
        val rawColor = v1.optString("color_value", "").trim()
            .ifEmpty { rackObj.optString("color_value", "").trim() }
        val rawMat = v1.optString("material_type", "").trim()
            .ifEmpty { rackObj.optString("material_type", "").trim() }
            .ifEmpty { v1.optString("material_name", "").trim() }

        val isEmpty = isInvalidValue(rawMat) && isInvalidValue(rawColor)

        if (isEmpty) {
            return SpoolHolderInfo(
                colorHex = "#666666",
                colorKey = "",
                material = "",
                isEmpty = true
            )
        }

        val colorHex = normalizeColorHex(rawColor)
        val colorKey = resolveColorKey(colorHex)
        val resolvedMat = resolveMaterialName(rawMat, sameMaps.typeIdToMaterial, remoteDb, assetDb)

        return SpoolHolderInfo(
            colorHex = colorHex,
            colorKey = colorKey,
            material = resolvedMat,
            isEmpty = false
        )
    }

    private fun parseFilesFromServerList(rawJson: String): List<LocalPrintFile> {
        return try {
            val arr = JSONObject(rawJson).optJSONArray("result") ?: return emptyList()
            val files = mutableListOf<LocalPrintFile>()
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val path = obj.optString("path", "").trim()
                    .ifEmpty { obj.optString("filename", "").trim() }
                if (path.isEmpty() || !path.lowercase().endsWith(".gcode")) continue
                val modified = obj.optDouble("modified", 0.0)
                val size = obj.optLong("size", 0L)
                files.add(
                    LocalPrintFile(
                        path = path,
                        displayName = cleanDisplayName(path),
                        modified = modified,
                        sizeBytes = size
                    )
                )
            }
            files.sortedByDescending { it.modified }
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun parseFilesFromHistory(rawJson: String): List<LocalPrintFile> {
        return try {
            val jobs = JSONObject(rawJson)
                .optJSONObject("result")
                ?.optJSONArray("jobs")
                ?: return emptyList()
            val seen = mutableSetOf<String>()
            val files = mutableListOf<LocalPrintFile>()
            for (i in 0 until jobs.length()) {
                val job = jobs.optJSONObject(i) ?: continue
                val rawName = job.optString("filename", "").trim()
                if (rawName.isEmpty() || !rawName.lowercase().endsWith(".gcode")) continue
                val norm = normalizeGcodePath(rawName)
                if (!seen.add(norm)) continue
                val startTime = job.optDouble("start_time", 0.0)
                files.add(
                    LocalPrintFile(
                        path = norm,
                        displayName = cleanDisplayName(norm),
                        modified = startTime,
                        sizeBytes = 0L
                    )
                )
            }
            files.sortedByDescending { it.modified }
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun fetchRecentGcodeFiles(ip: String, portsToTry: List<Int>, limit: Int = 5): List<LocalPrintFile> {
        var foundFiles: List<LocalPrintFile> = emptyList()
        var workingPort = portsToTry.firstOrNull() ?: 4408

        for (port in portsToTry) {
            val res = httpGet(
                "http://$ip:$port/server/files/list?root=gcodes",
                connectTimeoutMs = 2500,
                readTimeoutMs = 6500
            )
            if (res != null) {
                val parsed = parseFilesFromServerList(res)
                if (parsed.isNotEmpty()) {
                    foundFiles = parsed
                    workingPort = port
                    break
                }
            }
        }

        if (foundFiles.isEmpty()) {
            for (port in portsToTry) {
                val histRes = httpGet(
                    "http://$ip:$port/server/history/list?limit=20&order=desc",
                    connectTimeoutMs = 2000,
                    readTimeoutMs = 3500
                )
                if (histRes != null) {
                    val parsed = parseFilesFromHistory(histRes)
                    if (parsed.isNotEmpty()) {
                        foundFiles = parsed
                        workingPort = port
                        break
                    }
                }
            }
        }

        if (foundFiles.isEmpty()) return emptyList()

        val orderedPorts = listOf(workingPort) + portsToTry.filter { it != workingPort }
        return foundFiles
            .take(limit)
            .map { file ->
                val bmp = fetchThumbnailFromGcodeHeader(ip, orderedPorts, file.path, file.modified)
                file.copy(thumbnailBitmap = bmp)
            }
    }

    /**
     * Schnelle Live-Abfrage für das Home-Screen-Widget:
     * Der Spulenhalter steht immer an erster Position; bei vorhandenem CFS 1 folgen alle 4 Schächte (1A-1D).
     */
    fun fetchWidgetSummaryBlocking(ip: String, savedPort: String): WidgetLiveSummary {
        val cleanIp = ip.trim()
        if (cleanIp.isEmpty()) return WidgetLiveSummary()

        val candidatePorts = buildCandidatePorts(savedPort)
        for (port in candidatePorts) {
            val raw = httpGet(
                "http://$cleanIp:$port/printer/objects/query?print_stats&display_status&box&filament_rack",
                connectTimeoutMs = 1500,
                readTimeoutMs = 1800
            ) ?: continue

            try {
                val status = JSONObject(raw).optJSONObject("result")?.optJSONObject("status") ?: continue

                val printStats = status.optJSONObject("print_stats")
                val state = printStats?.optString("state", "") ?: ""
                val filename = printStats?.optString("filename", "") ?: ""
                val displayStatus = status.optJSONObject("display_status")
                var progress = displayStatus?.optDouble("progress", 0.0) ?: 0.0

                val printInfo = printStats?.optJSONObject("info")
                val currentLayer = printInfo?.optInt("current_layer", 0) ?: 0
                val totalLayers = printInfo?.optInt("total_layer", 0) ?: 0

                if (state == "complete") {
                    progress = 1.0
                } else if (state == "printing" && totalLayers > 0 && currentLayer > 0) {
                    val layerProgress = (currentLayer.toDouble() / totalLayers.toDouble()).coerceIn(0.0, 0.99)
                    if (layerProgress > progress) {
                        progress = layerProgress
                    }
                }
                val percent = (progress.coerceIn(0.0, 1.0) * 100.0).toInt()

                val remoteDb = loadCachedRemoteDatabase(cleanIp)
                val assetDb = loadAssetBaseDatabase()
                val boxObj = status.optJSONObject("box")
                val sameMaps = extractSameMaterialMaps(boxObj)
                val cfsBoxes = parseCrealityCfsBoxes(boxObj, sameMaps, remoteDb, assetDb)
                val spoolHolder = parseSpoolHolder(status.optJSONObject("filament_rack"), sameMaps, remoteDb, assetDb)

                val cfs1 = cfsBoxes.firstOrNull { it.boxNumber == 1 } ?: cfsBoxes.firstOrNull()
                val items = mutableListOf<WidgetFilamentItem>()

                // 1. Spulenhalter immer als allererstes Filament
                items.add(
                    WidgetFilamentItem(
                        colorHex = spoolHolder.colorHex,
                        material = if (!spoolHolder.isEmpty) spoolHolder.material.ifBlank { "/" } else "/",
                        isLoaded = !spoolHolder.isEmpty,
                        isSpoolHolder = true
                    )
                )

                // 2. Danach bei vorhandenem CFS 1 die Schächte 1A–1D
                if (cfs1 != null) {
                    cfs1.slots.take(4).forEach { slot ->
                        items.add(
                            WidgetFilamentItem(
                                colorHex = slot.colorHex,
                                material = if (slot.isLoaded) slot.material.ifBlank { "/" } else "/",
                                isLoaded = slot.isLoaded,
                                isSpoolHolder = false
                            )
                        )
                    }
                }

                return WidgetLiveSummary(
                    isOnline = true,
                    activePort = port,
                    state = state,
                    filename = filename,
                    progressPercent = percent,
                    hasCfs = cfs1 != null,
                    loadedFilaments = items
                )
            } catch (_: Exception) {
            }
        }
        return WidgetLiveSummary()
    }

    fun fetchPrinterInfo(
        ip: String,
        savedPort: String,
        forceDbCheck: Boolean = false,
        onResult: (PrinterLiveInfo) -> Unit
    ) {
        scope.launch {
            val info = withContext(Dispatchers.IO) {
                fetchPrinterInfoBlocking(ip.trim(), savedPort.trim(), forceDbCheck)
            }
            onResult(info)
        }
    }

    private fun fetchPrinterInfoBlocking(ip: String, savedPort: String, forceDbCheck: Boolean): PrinterLiveInfo {
        if (ip.isEmpty()) return PrinterLiveInfo(isOnline = false)

        val candidatePorts = buildCandidatePorts(savedPort)
        var activePort = -1
        var firmwareVersion = ""
        var initialStatusRaw: String? = null

        for (port in candidatePorts) {
            val infoRaw = httpGet("http://$ip:$port/printer/info", connectTimeoutMs = 2000, readTimeoutMs = 2500)
            if (infoRaw != null) {
                activePort = port
                try {
                    val res = JSONObject(infoRaw).optJSONObject("result")
                    firmwareVersion = res?.optString("software_version", "").orEmpty()
                } catch (_: Exception) {
                }
                break
            }
            val probeStatus = httpGet(
                "http://$ip:$port/printer/objects/query?print_stats&extruder&heater_bed&box&filament_rack",
                connectTimeoutMs = 2000,
                readTimeoutMs = 2500
            )
            if (probeStatus != null) {
                activePort = port
                initialStatusRaw = probeStatus
                break
            }
        }

        if (activePort == -1) {
            return PrinterLiveInfo(isOnline = false)
        }

        val orderedPorts = listOf(activePort) + candidatePorts.filter { it != activePort }

        var statusRaw = initialStatusRaw
        var statusObj: JSONObject? = null

        for (port in orderedPorts) {
            val raw = if (port == activePort && statusRaw != null) {
                statusRaw
            } else {
                httpGet(
                    "http://$ip:$port/printer/objects/query?print_stats&extruder&heater_bed&box&filament_rack",
                    connectTimeoutMs = 2000,
                    readTimeoutMs = 3000
                )
            }
            statusRaw = null
            if (raw != null) {
                try {
                    val parsed = JSONObject(raw).optJSONObject("result")?.optJSONObject("status")
                    if (parsed != null) {
                        statusObj = parsed
                        if (parsed.has("box") || parsed.has("filament_rack") || parsed.has("extruder")) {
                            activePort = port
                            break
                        }
                    }
                } catch (_: Exception) {
                }
            }
        }

        if (firmwareVersion.isEmpty()) {
            for (port in orderedPorts) {
                val infoRaw = httpGet("http://$ip:$port/printer/info", connectTimeoutMs = 1500, readTimeoutMs = 2000) ?: continue
                try {
                    firmwareVersion = JSONObject(infoRaw)
                        .optJSONObject("result")
                        ?.optString("software_version", "")
                        .orEmpty()
                    if (firmwareVersion.isNotEmpty()) break
                } catch (_: Exception) {
                }
            }
        }

        val remoteDb = syncRemoteMaterialDatabase(ip, activePort, forceDbCheck)
        val assetDb = loadAssetBaseDatabase()

        var printState = ""
        var extruderTemp = 0.0
        var extruderTarget = 0.0
        var bedTemp = 0.0
        var bedTarget = 0.0
        var cfsBoxes: List<CfsBoxInfo> = emptyList()
        var spoolHolder = SpoolHolderInfo(colorHex = "#666666", colorKey = "", material = "", isEmpty = true)

        if (statusObj != null) {
            try {
                val stats = statusObj.optJSONObject("print_stats")
                printState = stats?.optString("state", "").orEmpty()

                val extruder = statusObj.optJSONObject("extruder")
                extruderTemp = extruder?.optDouble("temperature", 0.0) ?: 0.0
                extruderTarget = extruder?.optDouble("target", 0.0) ?: 0.0

                val bed = statusObj.optJSONObject("heater_bed")
                bedTemp = bed?.optDouble("temperature", 0.0) ?: 0.0
                bedTarget = bed?.optDouble("target", 0.0) ?: 0.0

                val boxObj = statusObj.optJSONObject("box")
                val sameMaps = extractSameMaterialMaps(boxObj)

                cfsBoxes = parseCrealityCfsBoxes(boxObj, sameMaps, remoteDb, assetDb)
                spoolHolder = parseSpoolHolder(statusObj.optJSONObject("filament_rack"), sameMaps, remoteDb, assetDb)
            } catch (e: Exception) {
                Log.w(TAG, "Fehler beim Parsen des Druckerstatus: ${e.message}")
            }
        }

        if (cfsBoxes.isEmpty()) {
            val mmuRaw = httpGet("http://$ip:$activePort/printer/objects/query?mmu", connectTimeoutMs = 1500, readTimeoutMs = 2000)
            if (mmuRaw != null) {
                try {
                    val mmuObj = JSONObject(mmuRaw)
                        .optJSONObject("result")
                        ?.optJSONObject("status")
                        ?.optJSONObject("mmu")
                    cfsBoxes = parseGenericMmuBoxes(mmuObj, remoteDb, assetDb)
                } catch (_: Exception) {
                }
            }
        }

        val finalOrderedPorts = listOf(activePort) + candidatePorts.filter { it != activePort }
        val recentFiles = fetchRecentGcodeFiles(ip, finalOrderedPorts, limit = 5)

        return PrinterLiveInfo(
            isOnline = true,
            activePort = activePort,
            firmwareVersion = firmwareVersion,
            printState = printState,
            extruderTemp = extruderTemp,
            extruderTarget = extruderTarget,
            bedTemp = bedTemp,
            bedTarget = bedTarget,
            cfsBoxes = cfsBoxes,
            spoolHolder = spoolHolder,
            recentFiles = recentFiles
        )
    }

    fun startPrint(
        ip: String,
        port: Int,
        gcodePath: String,
        onResult: (Boolean) -> Unit
    ) {
        scope.launch {
            val ok = withContext(Dispatchers.IO) {
                val portsToTry = listOf(port, 4408, 7125).distinct()
                val normalized = normalizeGcodePath(gcodePath)
                val encoded = Uri.encode(normalized)
                var success = false

                for (p in portsToTry) {
                    var conn: HttpURLConnection? = null
                    try {
                        val url = URL("http://$ip:$p/printer/print/start?filename=$encoded")
                        conn = (url.openConnection() as HttpURLConnection).apply {
                            requestMethod = "POST"
                            connectTimeout = 3000
                            readTimeout = 3000
                            doOutput = true
                        }
                        if (conn.responseCode in 200..299) {
                            success = true
                            break
                        }
                    } catch (_: Exception) {
                    } finally {
                        conn?.disconnect()
                    }
                }
                success
            }
            onResult(ok)
        }
    }
}