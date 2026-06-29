package fi.okko.training_calculator

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import fi.okko.training_calculator.navigation.Route
import org.junit.Rule
import org.junit.Test

/**
 * Regression test for the dead bottom-bar tab that points at the NavHost start destination.
 *
 * Regime is the NavHost start destination, so tapping its bottom-bar item navigates to the
 * start destination. Before the fix [navigateTopLevel] used popUpTo(start, inclusive = false)
 * + launchSingleTop, which reused the existing start entry instead of bringing the Regime tab
 * to the foreground — the tap looked dead and the only way back to Regime was to restart the
 * app. This test drives the real [navigateTopLevel] and asserts that the start-destination tab
 * actually shows its screen again after navigating away.
 */
class BottomNavStartDestinationTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun tappingStartDestinationTab_returnsToItsScreen() {
        composeRule.setContent {
            val navController = rememberNavController()
            Column {
                Text(
                    text = "REGIME_TAB",
                    modifier = Modifier.clickable { navController.navigateTopLevel(Route.REGIME) }
                )
                Text(
                    text = "WORKOUT_TAB",
                    modifier = Modifier.clickable { navController.navigateTopLevel(Route.WORKOUT) }
                )
                NavHost(navController = navController, startDestination = Route.REGIME) {
                    composable(Route.REGIME) { Text("REGIME_SCREEN") }
                    composable(Route.WORKOUT) { Text("WORKOUT_SCREEN") }
                }
            }
        }

        // Fresh start lands on the Regime (start) destination.
        composeRule.onNodeWithText("REGIME_SCREEN").assertIsDisplayed()

        // Navigate away to a non-start tab.
        composeRule.onNodeWithText("WORKOUT_TAB").performClick()
        composeRule.onNodeWithText("WORKOUT_SCREEN").assertIsDisplayed()

        // Tap the Regime tab: it must bring the start destination back to the foreground.
        composeRule.onNodeWithText("REGIME_TAB").performClick()
        composeRule.onNodeWithText("REGIME_SCREEN").assertIsDisplayed()
    }
}
