# Release-ul nu folosește minificare (isMinifyEnabled = false) în hackathon.
# Dacă se pornește R8, păstrați clasele @Serializable din ro.vatra.core.model.
-keep class ro.vatra.core.model.** { *; }
