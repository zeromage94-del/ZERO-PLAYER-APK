/*
 * YumaPlayer (2026) | Modified work by MuwMix
 * ArchiveTune (2026) | Original work by © Rukamori
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.ui.utils

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import re.muwmix.yuma.R

/** "12 músicas"; com zero, "Nenhuma música" (o plural do português trata zero como singular: "0 música"). */
@Composable
fun songCountText(count: Int): String =
    if (count == 0) stringResource(R.string.no_songs) else pluralStringResource(R.plurals.n_song, count, count)
