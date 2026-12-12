package ro.vatra.sensors.call

import android.accessibilityservice.AccessibilityService
import android.view.accessibility.AccessibilityEvent

/**
 * Serviciul de accesibilitate (F1): evenimente de fereastră (ce aplicație e în față) pentru
 * APP_FOREGROUND și overlay-ul de avertizare peste ecranul de apel. Configurat în
 * res/xml/accessibility_config.xml: doar typeWindowStateChanged, fără conținutul ferestrei.
 * STUB din WP-00b; implementarea în WP-D2.
 */
class VatraAccessibilityService : AccessibilityService() {

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        // TODO(WP-D2): event.packageName într-o listă locală de aplicații bancare → {"type":"app_foreground"}.
    }

    override fun onInterrupt() {
        // Nimic de întrerupt: serviciul nu oferă feedback vocal.
    }
}
