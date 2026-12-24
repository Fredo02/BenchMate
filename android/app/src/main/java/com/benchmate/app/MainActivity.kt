package com.benchmate.app

import android.os.Bundle
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.benchmate.app.ui.theme.BenchMateTheme
import com.google.firebase.auth.FirebaseAuth

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            BenchMateTheme {
                BenchMatePlaceholderScreen()
            }
        }
    }
}

@Composable
fun BenchMatePlaceholderScreen(modifier: Modifier = Modifier) {
    var firebaseStatus by remember { mutableStateOf("Connecting to Firebase...") }

    LaunchedEffect(Unit) {
        val auth = FirebaseAuth.getInstance()
        val currentUser = auth.currentUser
        if (currentUser != null) {
            firebaseStatus = "Firebase Auth: OK (${currentUser.uid.take(8)}...)"
        } else {
            auth.signInAnonymously()
                .addOnSuccessListener { result ->
                    val uid = result.user?.uid?.take(8) ?: "unknown"
                    firebaseStatus = "Firebase Auth: OK ($uid...)"
                    Log.d("BenchMateFirebase", "Anonymous sign-in succeeded: $uid")
                }
                .addOnFailureListener { e ->
                    firebaseStatus = "Firebase Auth ERROR: ${e.message}"
                    Log.e("BenchMateFirebase", "Anonymous sign-in failed", e)
                }
        }
    }

    Scaffold(modifier = modifier.fillMaxSize()) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(24.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = "BenchMate — Ready",
                style = MaterialTheme.typography.headlineMedium
            )
            Text(
                text = firebaseStatus,
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.padding(top = 12.dp)
            )
        }
    }
}