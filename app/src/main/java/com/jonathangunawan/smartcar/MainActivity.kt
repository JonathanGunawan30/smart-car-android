package com.jonathangunawan.smartcar

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Scaffold
import androidx.compose.ui.Modifier
import com.jonathangunawan.smartcar.ui.SmartCarScreen
import com.jonathangunawan.smartcar.ui.theme.BgCanvas
import com.jonathangunawan.smartcar.ui.theme.SmartCarTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            SmartCarTheme {
                Scaffold(
                    modifier = Modifier.fillMaxSize(),
                    containerColor = BgCanvas
                ) { innerPadding ->
                    SmartCarScreen(
                        modifier = Modifier.padding(innerPadding)
                    )
                }
            }
        }
    }
}
