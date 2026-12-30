package id.min4.bellphysicalpilot;

import java.util.Locale;

/** Android and JVM use different mappings for the historical Indonesian language code. */
final class TtsVoicePolicy {
    private TtsVoicePolicy() {}
    static boolean indonesianCode(String language) {
        return "id".equals(language) || "in".equals(language);
    }
    static boolean indonesian(Locale locale) {
        return locale != null && indonesianCode(locale.getLanguage());
    }
    static boolean eligible(Locale locale, boolean networkRequired, boolean notInstalled) {
        return indonesian(locale) && !networkRequired && !notInstalled;
    }
}
