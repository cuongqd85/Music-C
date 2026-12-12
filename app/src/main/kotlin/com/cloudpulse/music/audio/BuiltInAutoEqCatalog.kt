package com.cloudpulse.music.audio

import java.util.Locale

enum class HeadphoneFormFactor(val label: String) {
  OVER_EAR("Over-Ear"),
  ON_EAR("On-Ear"),
  IEM("In-Ear (IEM)"),
  TWS("True Wireless")
}

/**
 * Curated built-in AutoEq Parametric EQ profile (Harman target) ready for 1-tap apply/save.
 */
data class BuiltInAutoEqEntry(
  val id: String,
  val modelName: String,
  val brand: String,
  val formFactor: HeadphoneFormFactor,
  val targetCurve: String,
  val preampDb: Float,
  val bands: List<PeqBand>
) {
  fun toAutoEqProfile(): AutoEqProfile = AutoEqProfile(
    suggestedName = "$brand $modelName",
    preampDb = preampDb,
    bands = bands.take(PeqBand.MAX_BANDS).map { it.sanitized() }
  )
}

/**
 * Pure-Kotlin exporter producing standard **AutoEq / Equalizer APO** `.txt` files
 * (100% round-trip compatible with [AutoEqParser.parse]).
 */
object AutoEqExporter {

  fun exportToText(
    presetName: String?,
    preampDb: Float,
    bands: List<PeqBand>
  ): String = buildString {
    val cleanTitle = presetName?.trim()?.takeIf { it.isNotBlank() }
    if (cleanTitle != null) {
      append("# ").append(cleanTitle).append('\n')
    }
    val safePreamp = preampDb.coerceIn(PeqBand.MIN_PREAMP_DB, PeqBand.MAX_PREAMP_DB)
    append(String.format(Locale.US, "Preamp: %.1f dB\n", safePreamp))

    bands.take(PeqBand.MAX_BANDS).forEachIndexed { idx, raw ->
      val band = raw.sanitized()
      val state = if (band.enabled) "ON" else "OFF"
      val typeToken = when (band.filterType) {
        PeqFilterType.PEAK -> "PK"
        PeqFilterType.LOW_SHELF -> "LSC"
        PeqFilterType.HIGH_SHELF -> "HSC"
      }
      val fcStr = if (kotlin.math.abs(band.freqHz - band.freqHz.toInt()) < 0.05f) {
        band.freqHz.toInt().toString()
      } else {
        String.format(Locale.US, "%.1f", band.freqHz)
      }
      append(
        String.format(
          Locale.US,
          "Filter %d: %s %s Fc %s Hz Gain %.1f dB Q %.2f\n",
          idx + 1,
          state,
          typeToken,
          fcStr,
          band.gainDb,
          band.q
        )
      )
    }
  }.trimEnd()

  fun suggestExportFileName(presetName: String?): String {
    val clean = presetName
      ?.trim()
      ?.replace(Regex("""[\\/:*?"<>|]+"""), " ")
      ?.replace(Regex("""\s+"""), " ")
      ?.trim()
      ?.takeIf { it.isNotBlank() }
      ?: "Music-C_PEQ"
    return "$clean ParametricEQ.txt"
  }
}

/**
 * Built-in catalog of popular headphones & IEMs tuned to the Harman target curve using
 * 64-bit Biquad Parametric EQ (`LSC` / `PK` / `HSC`).
 */
object BuiltInAutoEqCatalog {

  val ENTRIES: List<BuiltInAutoEqEntry> = listOf(
    BuiltInAutoEqEntry(
      id = "autoeq_sony_wh1000xm5",
      modelName = "WH-1000XM5",
      brand = "Sony",
      formFactor = HeadphoneFormFactor.OVER_EAR,
      targetCurve = "Harman Over-Ear 2018",
      preampDb = -4.2f,
      bands = listOf(
        PeqBand(105f, -3.6f, 0.70f, PeqFilterType.LOW_SHELF),
        PeqBand(190f, -2.8f, 1.15f, PeqFilterType.PEAK),
        PeqBand(420f, 1.8f, 1.40f, PeqFilterType.PEAK),
        PeqBand(1150f, -1.6f, 1.90f, PeqFilterType.PEAK),
        PeqBand(2450f, 3.8f, 1.65f, PeqFilterType.PEAK),
        PeqBand(4300f, 2.2f, 2.30f, PeqFilterType.PEAK),
        PeqBand(6800f, -2.1f, 3.20f, PeqFilterType.PEAK),
        PeqBand(10500f, 2.4f, 0.71f, PeqFilterType.HIGH_SHELF)
      )
    ),
    BuiltInAutoEqEntry(
      id = "autoeq_sony_wh1000xm4",
      modelName = "WH-1000XM4",
      brand = "Sony",
      formFactor = HeadphoneFormFactor.OVER_EAR,
      targetCurve = "Harman Over-Ear 2018",
      preampDb = -4.6f,
      bands = listOf(
        PeqBand(105f, -4.5f, 0.70f, PeqFilterType.LOW_SHELF),
        PeqBand(210f, -3.4f, 1.10f, PeqFilterType.PEAK),
        PeqBand(520f, 1.5f, 1.50f, PeqFilterType.PEAK),
        PeqBand(1500f, -1.8f, 2.00f, PeqFilterType.PEAK),
        PeqBand(2950f, 4.2f, 1.60f, PeqFilterType.PEAK),
        PeqBand(5200f, -2.6f, 3.50f, PeqFilterType.PEAK),
        PeqBand(7900f, 2.5f, 2.80f, PeqFilterType.PEAK),
        PeqBand(11000f, 2.0f, 0.71f, PeqFilterType.HIGH_SHELF)
      )
    ),
    BuiltInAutoEqEntry(
      id = "autoeq_sony_wf1000xm5",
      modelName = "WF-1000XM5",
      brand = "Sony",
      formFactor = HeadphoneFormFactor.TWS,
      targetCurve = "Harman In-Ear 2019",
      preampDb = -4.0f,
      bands = listOf(
        PeqBand(95f, -1.2f, 0.71f, PeqFilterType.LOW_SHELF),
        PeqBand(220f, -2.0f, 1.30f, PeqFilterType.PEAK),
        PeqBand(1200f, -1.1f, 1.80f, PeqFilterType.PEAK),
        PeqBand(2700f, 2.6f, 1.90f, PeqFilterType.PEAK),
        PeqBand(4600f, 3.5f, 2.10f, PeqFilterType.PEAK),
        PeqBand(7400f, -1.8f, 3.40f, PeqFilterType.PEAK),
        PeqBand(10500f, 2.4f, 0.71f, PeqFilterType.HIGH_SHELF)
      )
    ),
    BuiltInAutoEqEntry(
      id = "autoeq_airpods_pro_2",
      modelName = "AirPods Pro 2",
      brand = "Apple",
      formFactor = HeadphoneFormFactor.TWS,
      targetCurve = "Harman In-Ear 2019",
      preampDb = -3.4f,
      bands = listOf(
        PeqBand(85f, 1.6f, 0.71f, PeqFilterType.LOW_SHELF),
        PeqBand(250f, -1.8f, 1.20f, PeqFilterType.PEAK),
        PeqBand(1100f, -1.2f, 1.60f, PeqFilterType.PEAK),
        PeqBand(2900f, 1.9f, 2.00f, PeqFilterType.PEAK),
        PeqBand(4800f, 2.8f, 2.40f, PeqFilterType.PEAK),
        PeqBand(6900f, -2.2f, 3.60f, PeqFilterType.PEAK),
        PeqBand(11500f, 2.0f, 0.71f, PeqFilterType.HIGH_SHELF)
      )
    ),
    BuiltInAutoEqEntry(
      id = "autoeq_sennheiser_hd600",
      modelName = "HD 600",
      brand = "Sennheiser",
      formFactor = HeadphoneFormFactor.OVER_EAR,
      targetCurve = "Harman Over-Ear 2018",
      preampDb = -6.2f,
      bands = listOf(
        PeqBand(105f, 5.8f, 0.71f, PeqFilterType.LOW_SHELF),
        PeqBand(185f, -1.6f, 1.20f, PeqFilterType.PEAK),
        PeqBand(1250f, -1.0f, 1.70f, PeqFilterType.PEAK),
        PeqBand(3300f, -2.4f, 2.20f, PeqFilterType.PEAK),
        PeqBand(5400f, 1.6f, 2.60f, PeqFilterType.PEAK),
        PeqBand(8000f, -1.4f, 3.50f, PeqFilterType.PEAK),
        PeqBand(11000f, 2.2f, 0.71f, PeqFilterType.HIGH_SHELF)
      )
    ),
    BuiltInAutoEqEntry(
      id = "autoeq_sennheiser_hd650",
      modelName = "HD 650 / HD 6XX",
      brand = "Sennheiser",
      formFactor = HeadphoneFormFactor.OVER_EAR,
      targetCurve = "Harman Over-Ear 2018",
      preampDb = -6.0f,
      bands = listOf(
        PeqBand(105f, 5.4f, 0.71f, PeqFilterType.LOW_SHELF),
        PeqBand(210f, -2.2f, 1.10f, PeqFilterType.PEAK),
        PeqBand(1150f, -1.1f, 1.60f, PeqFilterType.PEAK),
        PeqBand(3100f, -1.6f, 2.00f, PeqFilterType.PEAK),
        PeqBand(5600f, 2.1f, 2.40f, PeqFilterType.PEAK),
        PeqBand(10000f, 2.8f, 0.71f, PeqFilterType.HIGH_SHELF)
      )
    ),
    BuiltInAutoEqEntry(
      id = "autoeq_ath_m50x",
      modelName = "ATH-M50x",
      brand = "Audio-Technica",
      formFactor = HeadphoneFormFactor.OVER_EAR,
      targetCurve = "Harman Over-Ear 2018",
      preampDb = -4.8f,
      bands = listOf(
        PeqBand(105f, -2.4f, 0.70f, PeqFilterType.LOW_SHELF),
        PeqBand(160f, -2.6f, 1.30f, PeqFilterType.PEAK),
        PeqBand(360f, 2.8f, 1.40f, PeqFilterType.PEAK),
        PeqBand(1800f, -1.8f, 2.10f, PeqFilterType.PEAK),
        PeqBand(3400f, 2.6f, 2.20f, PeqFilterType.PEAK),
        PeqBand(4900f, -3.8f, 3.80f, PeqFilterType.PEAK),
        PeqBand(7600f, 3.2f, 2.90f, PeqFilterType.PEAK),
        PeqBand(10500f, -1.8f, 0.71f, PeqFilterType.HIGH_SHELF)
      )
    ),
    BuiltInAutoEqEntry(
      id = "autoeq_moondrop_aria",
      modelName = "Aria / Aria 2",
      brand = "Moondrop",
      formFactor = HeadphoneFormFactor.IEM,
      targetCurve = "Harman In-Ear 2019",
      preampDb = -3.2f,
      bands = listOf(
        PeqBand(95f, 1.4f, 0.71f, PeqFilterType.LOW_SHELF),
        PeqBand(220f, -1.5f, 1.25f, PeqFilterType.PEAK),
        PeqBand(1450f, -1.0f, 1.80f, PeqFilterType.PEAK),
        PeqBand(3100f, 1.8f, 2.10f, PeqFilterType.PEAK),
        PeqBand(5200f, -2.2f, 3.50f, PeqFilterType.PEAK),
        PeqBand(8200f, -1.8f, 4.00f, PeqFilterType.PEAK),
        PeqBand(11500f, 2.2f, 0.71f, PeqFilterType.HIGH_SHELF)
      )
    ),
    BuiltInAutoEqEntry(
      id = "autoeq_moondrop_chu2",
      modelName = "Chu II",
      brand = "Moondrop",
      formFactor = HeadphoneFormFactor.IEM,
      targetCurve = "Harman In-Ear 2019",
      preampDb = -2.8f,
      bands = listOf(
        PeqBand(100f, 0.8f, 0.71f, PeqFilterType.LOW_SHELF),
        PeqBand(260f, -1.4f, 1.30f, PeqFilterType.PEAK),
        PeqBand(1700f, 1.2f, 1.80f, PeqFilterType.PEAK),
        PeqBand(3200f, 1.9f, 2.20f, PeqFilterType.PEAK),
        PeqBand(6200f, -2.6f, 3.60f, PeqFilterType.PEAK),
        PeqBand(11000f, 1.8f, 0.71f, PeqFilterType.HIGH_SHELF)
      )
    ),
    BuiltInAutoEqEntry(
      id = "autoeq_truthear_hexa",
      modelName = "Hexa",
      brand = "Truthear",
      formFactor = HeadphoneFormFactor.IEM,
      targetCurve = "Harman In-Ear 2019",
      preampDb = -4.2f,
      bands = listOf(
        PeqBand(105f, 3.6f, 0.71f, PeqFilterType.LOW_SHELF),
        PeqBand(280f, -1.0f, 1.40f, PeqFilterType.PEAK),
        PeqBand(1600f, -0.8f, 1.90f, PeqFilterType.PEAK),
        PeqBand(3400f, 1.4f, 2.20f, PeqFilterType.PEAK),
        PeqBand(6500f, -1.6f, 3.40f, PeqFilterType.PEAK),
        PeqBand(12000f, 1.5f, 0.71f, PeqFilterType.HIGH_SHELF)
      )
    ),
    BuiltInAutoEqEntry(
      id = "autoeq_koss_porta_pro",
      modelName = "Porta Pro",
      brand = "Koss",
      formFactor = HeadphoneFormFactor.ON_EAR,
      targetCurve = "Harman Over-Ear 2018",
      preampDb = -6.4f,
      bands = listOf(
        PeqBand(55f, 4.2f, 0.71f, PeqFilterType.LOW_SHELF),
        PeqBand(165f, -4.8f, 0.95f, PeqFilterType.PEAK),
        PeqBand(650f, 1.4f, 1.40f, PeqFilterType.PEAK),
        PeqBand(2100f, -1.6f, 2.00f, PeqFilterType.PEAK),
        PeqBand(3800f, 4.5f, 1.80f, PeqFilterType.PEAK),
        PeqBand(6800f, 3.2f, 2.40f, PeqFilterType.PEAK),
        PeqBand(10500f, 3.0f, 0.71f, PeqFilterType.HIGH_SHELF)
      )
    )
  )

  fun filter(query: String, formFactor: HeadphoneFormFactor? = null): List<BuiltInAutoEqEntry> {
    val q = query.trim().lowercase(Locale.US)
    return ENTRIES.filter { entry ->
      val typeOk = formFactor == null || entry.formFactor == formFactor
      val queryOk = q.isEmpty() ||
        entry.modelName.lowercase(Locale.US).contains(q) ||
        entry.brand.lowercase(Locale.US).contains(q) ||
        "${entry.brand} ${entry.modelName}".lowercase(Locale.US).contains(q)
      typeOk && queryOk
    }
  }
}
