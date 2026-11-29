package org.example.project.chat.domain

data class GenerationRequest(val context: GenerationContext? = null, val message: String)
