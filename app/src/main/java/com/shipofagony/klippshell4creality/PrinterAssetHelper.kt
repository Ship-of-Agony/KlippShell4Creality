package com.shipofagony.klippshell4creality

import android.content.Context
import java.util.Locale

object PrinterAssetHelper {

    val printerMap: Map<String, String> = mapOf(
        "CR-10" to "cr_10",
        "CR-10 SE" to "cr_10se",
        "CR-10 Smart" to "cr_10smart",
        "CR-10 Smart Pro" to "cr_10smartpro",
        "CR-10S Pro V2" to "cr_10sprov2",
        "CR-20 Pro" to "cr_20pro",
        "CR-30" to "cr_30",
        "CR-6 SE" to "cr_6se",
        "CR-M4" to "cr_m4",
        "CR-M4 SE" to "cr_m4se",
        "Custom Printer" to "custem",
        "Ender 2 Pro" to "ender_2pro",
        "Ender 3" to "ender_3",
        "Ender 3 Max" to "ender_3max",
        "Ender 3 Max Neo" to "ender_3maxneo",
        "Ender 3 Neo" to "ender_3neo",
        "Ender 3 S1" to "ender_3s1",
        "Ender 3 S1 Plus" to "ender_3s1plus",
        "Ender 3 S1 Pro" to "ender_3s1pro",
        "Ender 3 V2" to "ender_3v2",
        "Ender 3 V3" to "ender_3v3",
        "Ender 3 V3 KE" to "ender_3v3ke",
        "Ender 3 V3 Plus" to "ender_3v3plus",
        "Ender 3 V3 SE" to "ender_3v3se",
        "Ender 4" to "ender_3v4",
        "Ender 5 Max" to "ender_5max",
        "Ender 5 Plus" to "ender_5plus",
        "Ender 5 S1" to "ender_5s1",
        "GS-01" to "gs_01",
        "GS-02" to "gs_02",
        "GS-03" to "gs_03",
        "GS-04" to "gs_04",
        "HI" to "hi",
        "K1" to "k1",
        "K1C" to "k1c",
        "K1 Max" to "k1max",
        "K1 SE" to "k1se",
        "K2" to "k2",
        "K2 Plus" to "k2plus",
        "K2 Pro" to "k2pro",
        "K2 SE" to "k2se",
        "K3" to "k3",
        "Sermoon D3" to "sermoond3",
        "Sermoon D3 Pro" to "sermoond3pro",
        "Sermoon M300" to "sermoonm300",
        "Sermoon V1 Pro" to "sermoonv1pro",
        "Sonic Pad (Ender 3 S1)" to "sonic_ender_3s1",
        "Sonic Pad (Ender 5 S1)" to "sonic_ender_5s1",
        "Spark Xi7" to "sparkxi7"
    )

    private val aliasMap: Map<String, String> = mapOf(
        "custom" to "custem",
        "custem" to "custem",
        "ender3v4" to "ender_3v4",
        "ender4" to "ender_3v4",
        "crealityk3" to "k3",
        "sonicender3s1" to "sonic_ender_3s1",
        "sonicpadender3s1" to "sonic_ender_3s1",
        "sonicender5s1" to "sonic_ender_5s1",
        "sonicpadender5s1" to "sonic_ender_5s1",
        "sparkxi7" to "sparkxi7"
    )

    private val normalizedPrinterMap: Map<String, String> by lazy {
        buildMap {
            printerMap.forEach { (displayName, assetKey) ->
                put(normalizeModelKey(displayName), assetKey)
            }
            aliasMap.forEach { (alias, assetKey) ->
                put(alias, assetKey)
            }
        }
    }

    val supportedModels: Array<String>
        get() = printerMap.keys.toTypedArray()

    private fun normalizeModelKey(rawModel: String): String {
        return rawModel.lowercase(Locale.ROOT)
            .replace(Regex("[^a-z0-9]"), "")
    }

    fun resolvePrinterImageRes(
        context: Context,
        modelName: String,
        fallbackRes: Int = R.mipmap.ic_launcher
    ): Int {
        val trimmed = modelName.trim()
        if (trimmed.isEmpty()) return fallbackRes

        val mappedName = printerMap[trimmed]
            ?: normalizedPrinterMap[normalizeModelKey(trimmed)]
            ?: trimmed.lowercase(Locale.ROOT).replace(" ", "").replace("-", "_")

        val resourceName = "printer_$mappedName"
        val resId = context.resources.getIdentifier(resourceName, "drawable", context.packageName)
        return if (resId != 0) resId else fallbackRes
    }

    fun cleanPrintObjectName(rawFilename: String): String {
        if (rawFilename.isBlank()) return ""
        var name = rawFilename.substringAfterLast('/').substringAfterLast('\\').trim()

        // 1. G-Code-Endung entfernen
        name = name.replace(Regex("\\.(gcode|gco|g)$", RegexOption.IGNORE_CASE), "")

        // 2. Falls .stl / .3mf / .obj im Namen vorkommt (auch vor Unterstrichen wie Modell1.stl_pla), ab dort abschneiden
        val meshExtMatch = Regex("\\.(stl|3mf|obj)(?=$|[^a-zA-Z0-9]|_)", RegexOption.IGNORE_CASE).find(name)
        if (meshExtMatch != null && meshExtMatch.range.first > 0) {
            name = name.substring(0, meshExtMatch.range.first)
        }

        // 3. Typische Slicer-Anhänge (Material, Zeit, Schichthöhe, Düse, Drucker) ab dem ersten Tag abschneiden
        val slicerTagRegex = Regex(
            "(?:[\\s_\\-]+)(?:(?:hyper[\\s_\\-]*)?(?:pla|petg|abs|asa|tpu|tpe|pa\\d*|nylon|pc|hips|pva|pet)(?:[\\s_\\-]*(?:cf|gf|silk|matte|plus|pro|hf|glow))?|\\d+h\\d*m?|\\d+m\\d*s?|\\d+(?:\\.\\d+)?mm|k1(?:c|max|se)?|k2(?:plus|pro|se)?|ender\\d*|cr\\d*)(?:$|[^a-zA-Z0-9].*)",
            RegexOption.IGNORE_CASE
        )
        val tagMatch = slicerTagRegex.find(name)
        if (tagMatch != null && tagMatch.range.first > 0) {
            name = name.substring(0, tagMatch.range.first)
        }

        // 4. Übrige Trennzeichen am Rand bereinigen
        name = name.trim(' ', '_', '-', '.')
        return name.ifEmpty {
            rawFilename.substringAfterLast('/').substringAfterLast('\\')
                .replace(Regex("\\.(gcode|gco|g)$", RegexOption.IGNORE_CASE), "")
                .replace(Regex("\\.(stl|3mf|obj)$", RegexOption.IGNORE_CASE), "")
                .trim()
        }
    }
}