package ai.nexus.local

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { NexusApp() }
    }
}

@Composable
private fun NexusApp() {
    MaterialTheme {
        Surface(Modifier.fillMaxSize()) {
            Column(
                Modifier.fillMaxSize().padding(24.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text("NEXUS AI", style = MaterialTheme.typography.headlineLarge)
                Text("الإصدار 0.1.0", style = MaterialTheme.typography.titleMedium)
                Text("مساعد محلي مفتوح المصدر", Modifier.padding(top = 12.dp))
                Text("النواة قيد التأسيس — لا يوجد اتصال سحابي.", Modifier.padding(top = 8.dp))
                Button(onClick = {}, Modifier.padding(top = 20.dp)) {
                    Text("بدء المحادثة — قريباً")
                }
            }
        }
    }
}
