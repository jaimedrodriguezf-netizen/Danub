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
import com.danub.v2.ui.theme.Danub2Theme
import com.danub.v2.ui.update.UpdateDialogHost
import com.danub.v2.ui.update.UpdateViewModel

@Composable
fun Danub2App(updateViewModel: UpdateViewModel) {
    Danub2Theme {
        Surface(
            modifier = Modifier.fillMaxSize(),
            color = MaterialTheme.colorScheme.background
        ) {
            var showEvaluator by rememberSaveable { mutableStateOf(false) }
            Box(modifier = Modifier.fillMaxSize()) {
                if (showEvaluator) {
                    OfferEvaluatorScreen(onBack = { showEvaluator = false })
                } else {
                    HomeScreen(
                        updateViewModel = updateViewModel,
                        onOpenEvaluator = { showEvaluator = true }
                    )
                }
                UpdateDialogHost(updateViewModel)
            }
        }
    }
}
