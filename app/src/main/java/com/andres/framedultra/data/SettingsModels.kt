package com.andres.framedultra.data

enum class DirectorStyle(
    val displayName: String,
    val systemPromptHint: String
) {
    LEICA_STREET(
        displayName = "Leica Street",
        systemPromptHint = "Prioritize decisive moments, candid human scale, and crisp urban geometry."
    ),
    ARCHITECTURAL_GEOMETRY(
        displayName = "Architectural Geometry",
        systemPromptHint = "Seek vanishing lines, symmetry, brutalist textures, and telephoto compression."
    ),
    INTIMATE_PORTRAIT(
        displayName = "Intimate Portrait",
        systemPromptHint = "Isolate expressive subjects with 70mm-100mm framing and natural falloff."
    ),
    CINEMATIC_NOIR(
        displayName = "Cinematic Noir",
        systemPromptHint = "Focus on dramatic chiaroscuro, rim lighting, silhouettes, and negative space."
    ),
    NATURAL_DOCUMENTARY(
        displayName = "Natural Documentary",
        systemPromptHint = "Balance subject context with clean environmental storytelling and truthful exposure."
    );

    companion object {
        fun fromStoredName(name: String?): DirectorStyle {
            return entries.firstOrNull { it.name == name } ?: LEICA_STREET
        }
    }
}

data class AppSettings(
    val apiKey: String = "",
    val selectedModelId: String = DEFAULT_MODEL_ID,
    val customModelId: String = "",
    val directorStyle: DirectorStyle = DirectorStyle.LEICA_STREET,
    val autoShootEnabled: Boolean = false
) {
    val effectiveModelId: String
        get() = customModelId.trim().ifBlank { selectedModelId.trim().ifBlank { DEFAULT_MODEL_ID } }

    companion object {
        const val DEFAULT_MODEL_ID = "gemini-4.0-flash"
    }
}
