package com.danub.v2

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import com.danub.v2.ui.Danub2App
import com.danub.v2.ui.update.UpdateViewModel

class MainActivity : ComponentActivity() {

    private val updateViewModel: UpdateViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent { Danub2App(updateViewModel) }
    }

    override fun onResume() {
        super.onResume()
        updateViewModel.autoCheckIfIdle()
    }
}
