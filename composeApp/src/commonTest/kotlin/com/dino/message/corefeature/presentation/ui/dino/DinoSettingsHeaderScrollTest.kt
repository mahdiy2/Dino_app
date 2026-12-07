package com.dino.message.corefeature.presentation.ui.dino

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class DinoSettingsHeaderScrollTest {
    @Test
    fun reversalsBetweenThresholdsPreserveTheCurrentHeading() {
        assertFalse(nextSettingsTitleCollapsed(false, 0, 55, 56f, 24f))
        assertTrue(nextSettingsTitleCollapsed(false, 0, 56, 56f, 24f))
        assertTrue(nextSettingsTitleCollapsed(true, 0, 40, 56f, 24f))
        assertTrue(nextSettingsTitleCollapsed(true, 0, 25, 56f, 24f))
        assertFalse(nextSettingsTitleCollapsed(true, 0, 24, 56f, 24f))
        assertFalse(nextSettingsTitleCollapsed(false, 0, 40, 56f, 24f))
    }

    @Test
    fun flingingPastTheLargeTitleCollapsesEvenWhenTheNextItemHasZeroOffset() {
        assertTrue(nextSettingsTitleCollapsed(false, 1, 0, 56f, 24f))
        assertFalse(nextSettingsTitleCollapsed(true, 0, 0, 56f, 24f))
    }
}
