package com.danub.v2.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import com.danub.v2.ui.evaluator.OfferEvaluatorScreen
import com.danub.v2.ui.home.HomeScreen
import com.danub.v2.ui.test.OfferReadingTestScreen
import com.danub.v2.ui.theme.Danub2Theme
import com.danub.v2.ui.update.UpdateDialogHost
import com.danub.v2.ui.update.UpdateViewModel

private const val SCREEN_HOME = "home"
private const val SCREEN_EVALUATOR = "evaluator"
private const val SCREEN_READING_TEST = "reading_test"

@Composable
fun Danub2App(updateViewModel: UpdateViewModel) {
    Danub2Theme {
        Surface(
            modifier = Modifier.fillMaxSize(),
            color = MaterialTheme.colorScheme.background
        ) {
            var screen by rememberSaveable { mutableStateOf(SCREEN_HOME) }
            Box(modifier = Modifier.fillMaxSize()) {
                when (screen) {
                    SCREEN_EVALUATOR -> OfferEvaluatorScreen(onBack = { screen = SCREEN_HOME })
                    SCREEN_READING_TEST -> OfferReadingTestScreen(onBack = { screen = SCREEN_HOME })
                    else -> HomeScreen(
                        updateViewModel = updateViewModel,
                        onOpenEvaluator = { screen = SCREEN_EVALUATOR },
                        onOpenReadingTest = { screen = SCREEN_READING_TEST }
                    )
                }
                UpdateDialogHost(updateViewModel)
            }
        }
    }
}
