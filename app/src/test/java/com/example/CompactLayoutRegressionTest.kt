package com.example

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.example.data.BankAccount
import com.example.ui.components.IranianBankCard
import com.example.ui.components.ScrollableFormDialog
import com.example.ui.theme.MyApplicationTheme
import com.example.util.IranianBankHelper
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "fa-rIR-w320dp-h560dp-xhdpi")
class CompactLayoutRegressionTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun allCardDigitsStayInOneLineAtLargeFontSizeInRtl() {
        val bank = BankAccount(bankName = "بانک آزمایشی", cardNumber = "1234567890123456", cardHolder = "دارنده آزمایشی")
        val displayNumber = IranianBankHelper.formatCardNumber(bank.cardNumber)
        compose.setContent {
            MyApplicationTheme {
                CompositionLocalProvider(
                    LocalLayoutDirection provides LayoutDirection.Rtl,
                    LocalDensity provides Density(LocalDensity.current.density, 1.4f)
                ) {
                    IranianBankCard(bank, modifier = Modifier.width(256.dp), showActions = false)
                }
            }
        }

        val copies = compose.onAllNodesWithText(displayNumber, useUnmergedTree = true)
        copies.assertCountEquals(2)
        for (index in 0..1) {
            val layouts = mutableListOf<TextLayoutResult>()
            copies[index].performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
            val layout = layouts.single()
            assertEquals(1, layout.lineCount)
            assertFalse(layout.isLineEllipsized(0))
            assertEquals(displayNumber, layout.layoutInput.text.text)
        }
    }

    @Test
    fun fieldsAndSaveAtTheEndOfOneLongDialogItemAreReachable() {
        var saved = false
        compose.setContent {
            MyApplicationTheme {
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                    ScrollableFormDialog(title = "حساب اشخاص", closeLabel = "بستن", onDismiss = {}) {
                        item {
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                repeat(12) { index ->
                                    OutlinedTextField(
                                        value = "",
                                        onValueChange = {},
                                        label = { Text("فیلد " + (index + 1)) },
                                        singleLine = true,
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                }
                                Button(onClick = { saved = true }) { Text("ثبت شخص") }
                            }
                        }
                    }
                }
            }
        }

        compose.onNodeWithText("بستن").assertIsDisplayed()
        compose.onNodeWithText("ثبت شخص").performScrollTo().assertIsDisplayed().performClick()
        compose.onNodeWithText("بستن").assertIsDisplayed()
        compose.runOnIdle { assertTrue(saved) }
    }
}
