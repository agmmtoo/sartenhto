package com.agmmtoo.sartenhto

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import com.agmmtoo.sartenhto.editor.EditorScreen
import com.agmmtoo.sartenhto.editor.EditorViewModel
import com.agmmtoo.sartenhto.ui.theme.SartenhtoTheme

class MainActivity : ComponentActivity() {
    private val viewModel: EditorViewModel by viewModels { EditorViewModel.Factory }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            SartenhtoTheme {
                EditorScreen(viewModel)
            }
        }
    }
}
