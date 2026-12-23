package org.example.project

import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.arkivanov.decompose.retainedComponent
import org.example.project.di.createAppComponent

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val component = retainedComponent { componentContext ->
            createAppComponent((application as PromptApplication).dependencies, componentContext)
        }
        setContent {
            var isAuthScreen by remember(component) {
                mutableStateOf(component.stack.value.active.instance is AppRoot.Child.Auth)
            }
            DisposableEffect(component) {
                val subscription = component.stack.subscribe {
                    isAuthScreen = it.active.instance is AppRoot.Child.Auth
                }
                onDispose { subscription.cancel() }
            }
            DisposableEffect(isAuthScreen) {
                if (isAuthScreen) {
                    window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
                } else {
                    window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
                }
                onDispose { window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE) }
            }
            App(component)
        }
    }
}
