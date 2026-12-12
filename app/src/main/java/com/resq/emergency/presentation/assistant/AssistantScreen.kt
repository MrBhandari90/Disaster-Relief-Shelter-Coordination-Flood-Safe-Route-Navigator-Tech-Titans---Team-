package com.resq.emergency.presentation.assistant

import androidx.compose.runtime.Composable
import com.resq.emergency.core.ui.*

@Composable
fun AssistantScreen() = ScreenColumn("Assistant") {
    InfoCard("Not available", "The assistant does not give emergency advice yet.")
    UnavailableButton("Ask a question (unavailable)")
}
