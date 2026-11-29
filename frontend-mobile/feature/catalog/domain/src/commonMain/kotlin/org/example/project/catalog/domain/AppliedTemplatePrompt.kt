package org.example.project.catalog.domain

data class AppliedTemplatePrompt(
    val text: String,
    val templateVersionId: String,
    val parameters: Map<String, String>,
)
