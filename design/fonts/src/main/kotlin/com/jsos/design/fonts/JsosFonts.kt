package com.jsos.design.fonts

import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight

// The three JSOS faces, bundled once for every surface. All are variable or static TTFs under
// the SIL Open Font License (see OFL-IBM-Plex.txt and OFL-JetBrains-Mono.txt next to this
// module and the notice in COPYRIGHT).

/** IBM Plex Sans (variable, weight axis): UI text on Core and Watch. */
val PlexSans =
    FontFamily(
        variable(R.font.ibm_plex_sans_variable, FontWeight.Normal, 400),
        variable(R.font.ibm_plex_sans_variable, FontWeight.Medium, 500),
        variable(R.font.ibm_plex_sans_variable, FontWeight.SemiBold, 600),
    )

/** IBM Plex Mono: sessions, models, values, labels and commands on Core and Watch. */
val PlexMono =
    FontFamily(
        Font(R.font.ibm_plex_mono_regular, weight = FontWeight.Normal),
        Font(R.font.ibm_plex_mono_medium, weight = FontWeight.Medium),
    )

/** JetBrains Mono (variable, weight axis): everything on the glasses HUD. */
val JetBrainsMono =
    FontFamily(
        variable(R.font.jetbrains_mono_variable, FontWeight.Normal, 400),
        variable(R.font.jetbrains_mono_variable, FontWeight.Medium, 500),
    )

private fun variable(
    resId: Int,
    weight: FontWeight,
    axisWeight: Int,
): Font = Font(resId, weight = weight, variationSettings = FontVariation.Settings(FontVariation.weight(axisWeight)))
