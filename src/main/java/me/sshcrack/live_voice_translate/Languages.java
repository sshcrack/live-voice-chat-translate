package me.sshcrack.live_voice_translate;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/** Target languages supported by Gemini Live Translate (docs: live-translate, "Supported languages"). */
public final class Languages {

    public static final class Language {
        public final String code;
        public final String name;

        Language(String code, String name) {
            this.code = code;
            this.name = name;
        }

        public String label() {
            return name + " (" + code + ")";
        }
    }

    public static final List<Language> ALL = Collections.unmodifiableList(Arrays.asList(
            new Language("af", "Afrikaans"),
            new Language("ak", "Akan"),
            new Language("sq", "Albanian"),
            new Language("am", "Amharic"),
            new Language("ar", "Arabic"),
            new Language("hy", "Armenian"),
            new Language("az", "Azerbaijani"),
            new Language("eu", "Basque"),
            new Language("be", "Belarusian"),
            new Language("bn", "Bengali"),
            new Language("bg", "Bulgarian"),
            new Language("my", "Burmese (Myanmar)"),
            new Language("ca", "Catalan"),
            new Language("zh-Hans", "Chinese (Simplified)"),
            new Language("zh-Hant", "Chinese (Traditional)"),
            new Language("hr", "Croatian"),
            new Language("cs", "Czech"),
            new Language("da", "Danish"),
            new Language("nl", "Dutch"),
            new Language("en", "English"),
            new Language("et", "Estonian"),
            new Language("fil", "Filipino"),
            new Language("fi", "Finnish"),
            new Language("fr", "French"),
            new Language("gl", "Galician"),
            new Language("ka", "Georgian"),
            new Language("de", "German"),
            new Language("el", "Greek"),
            new Language("gu", "Gujarati"),
            new Language("ha", "Hausa"),
            new Language("he", "Hebrew"),
            new Language("hi", "Hindi"),
            new Language("hu", "Hungarian"),
            new Language("is", "Icelandic"),
            new Language("id", "Indonesian"),
            new Language("it", "Italian"),
            new Language("ja", "Japanese"),
            new Language("jv", "Javanese"),
            new Language("kn", "Kannada"),
            new Language("kk", "Kazakh"),
            new Language("km", "Khmer"),
            new Language("rw", "Kinyarwanda"),
            new Language("ko", "Korean"),
            new Language("lo", "Lao"),
            new Language("lv", "Latvian"),
            new Language("lt", "Lithuanian"),
            new Language("mk", "Macedonian"),
            new Language("ms", "Malay"),
            new Language("ml", "Malayalam"),
            new Language("mr", "Marathi"),
            new Language("mn", "Mongolian"),
            new Language("ne", "Nepali"),
            new Language("no", "Norwegian"),
            new Language("fa", "Persian"),
            new Language("pl", "Polish"),
            new Language("pt-BR", "Portuguese (Brazil)"),
            new Language("pt-PT", "Portuguese (Portugal)"),
            new Language("pa", "Punjabi"),
            new Language("ro", "Romanian"),
            new Language("ru", "Russian"),
            new Language("sr", "Serbian"),
            new Language("sd", "Sindhi"),
            new Language("si", "Sinhala"),
            new Language("sk", "Slovak"),
            new Language("sl", "Slovenian"),
            new Language("es", "Spanish"),
            new Language("su", "Sundanese"),
            new Language("sw", "Swahili"),
            new Language("sv", "Swedish"),
            new Language("ta", "Tamil"),
            new Language("te", "Telugu"),
            new Language("th", "Thai"),
            new Language("tr", "Turkish"),
            new Language("uk", "Ukrainian"),
            new Language("ur", "Urdu"),
            new Language("uz", "Uzbek"),
            new Language("vi", "Vietnamese"),
            new Language("zu", "Zulu")
    ));

    private Languages() {
    }

    public static Language byCode(String code) {
        if (code == null) return null;
        for (Language language : ALL) {
            if (language.code.equalsIgnoreCase(code)) return language;
        }
        return null;
    }

    /** Display label for a code; unknown codes are shown as-is. */
    public static String label(String code) {
        Language language = byCode(code);
        return language != null ? language.label() : code;
    }

    /**
     * Maps a Minecraft language setting such as {@code de_de}, {@code pt_br} or {@code zh_tw} to a supported
     * code. Falls back to English.
     */
    public static String fromMinecraft(String minecraftCode) {
        if (minecraftCode == null || minecraftCode.isEmpty()) return "en";
        String mc = minecraftCode.toLowerCase(Locale.ROOT);
        switch (mc) {
            case "pt_br": return "pt-BR";
            case "pt_pt": return "pt-PT";
            case "zh_cn": return "zh-Hans";
            case "zh_tw":
            case "zh_hk": return "zh-Hant";
            case "nn_no":
            case "nb_no":
            case "no_no": return "no";
            case "fil_ph": return "fil";
            default:
                String prefix = mc.contains("_") ? mc.substring(0, mc.indexOf('_')) : mc;
                Language language = byCode(prefix);
                return language != null ? language.code : "en";
        }
    }

    /** Languages whose name or code contains {@code query} (case-insensitive); all of them for a blank query. */
    public static List<Language> search(String query) {
        String q = query == null ? "" : query.trim().toLowerCase(Locale.ROOT);
        List<Language> result = new ArrayList<>();
        for (Language language : ALL) {
            if (q.isEmpty() || language.name.toLowerCase(Locale.ROOT).contains(q) || language.code.toLowerCase(Locale.ROOT).startsWith(q)) {
                result.add(language);
            }
        }
        return result;
    }
}
