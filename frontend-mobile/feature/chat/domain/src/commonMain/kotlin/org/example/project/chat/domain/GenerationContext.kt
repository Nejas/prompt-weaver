package org.example.project.chat.domain

data class GenerationContext(
    val templateVersionId: String? = null,
    val parameters: Map<String, String> = emptyMap(),
    val localPrompt: String? = null,
) {
    init {
        require(templateVersionId == null || templateVersionId.isNotBlank())
        require(localPrompt == null || localPrompt.isNotBlank())
        require(templateVersionId == null || localPrompt == null)
        require(templateVersionId != null || parameters.isEmpty())
    }
}
