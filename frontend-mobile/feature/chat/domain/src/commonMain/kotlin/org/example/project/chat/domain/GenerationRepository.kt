package org.example.project.chat.domain

fun interface GenerationRepository {
    suspend fun generate(request: GenerationRequest): GenerationResult
}
