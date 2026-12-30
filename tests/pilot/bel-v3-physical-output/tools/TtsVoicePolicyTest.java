package id.min4.bellphysicalpilot;
import java.util.Locale;

public final class TtsVoicePolicyTest {
    private static int count;
    private static void test(boolean condition, String label) {
        if (!condition) throw new AssertionError(label);
        ++count;
        System.out.println("PASS " + label);
    }
    public static void main(String[] args) {
        Locale modern = Locale.forLanguageTag("id-ID");
        Locale legacy = new Locale("in", "ID");
        System.out.println("JVM_TTS_LOCALE modern_raw=" + modern.getLanguage()
            + " legacy_raw=" + legacy.getLanguage() + " modern_tag=" + modern.toLanguageTag());
        test(TtsVoicePolicy.indonesianCode("id"), "Modern raw code accepted");
        test(TtsVoicePolicy.indonesianCode("in"), "Legacy raw code accepted");
        test(!TtsVoicePolicy.indonesianCode("en"), "English raw code rejected");
        test(!TtsVoicePolicy.indonesianCode("ind"), "Unexpected raw code rejected");
        test(!TtsVoicePolicy.indonesianCode(null), "Null raw code rejected");
        test(TtsVoicePolicy.indonesian(modern), "Modern Indonesian Locale accepted");
        test(TtsVoicePolicy.indonesian(legacy), "Legacy Indonesian Locale accepted");
        test(TtsVoicePolicy.eligible(modern, false, false), "Installed offline modern voice eligible");
        test(TtsVoicePolicy.eligible(legacy, false, false), "Installed offline legacy voice eligible");
        test(!TtsVoicePolicy.eligible(modern, true, false), "Network-required Indonesian voice rejected");
        test(!TtsVoicePolicy.eligible(legacy, false, true), "Uninstalled offline Indonesian voice rejected");
        test(!TtsVoicePolicy.eligible(Locale.ENGLISH, false, false)
            && !TtsVoicePolicy.eligible(null, false, false), "Foreign and missing locales rejected");
        System.out.println("TOTAL " + count + " TTS locale policy checks PASS (pure Java, no actual TTS)");
    }
}
