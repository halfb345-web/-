package dz.bil.closer;

/** Button texts in the phone's Settings app. Matching is exact on purpose:
 *  a loose match could hit "Clear data" and wipe an app's accounts. */
final class Labels {
    static final String[] FORCE_STOP = {"Force stop", "إيقاف إجباري", "فرض الإيقاف", "إيقاف قسري", "فرض إيقاف", "Forcer l'arrêt", "Forcer l’arrêt"};
    static final String[] OK = {"OK", "Force stop", "موافق", "حسنًا", "حسنا", "إيقاف إجباري", "فرض الإيقاف", "إيقاف قسري", "Forcer l'arrêt", "Forcer l’arrêt"};
    static final String[] STORAGE = {"Storage", "Storage & cache", "Storage and cache", "التخزين", "وحدة التخزين", "مساحة التخزين", "التخزين وذاكرة التخزين المؤقت", "مساحة التخزين وذاكرة التخزين المؤقت", "Stockage", "Stockage et cache"};
    static final String[] CLEAR_CACHE = {"Clear cache", "مسح ذاكرة التخزين المؤقت", "مسح التخزين المؤقت", "محو التخزين المؤقت", "محو ذاكرة التخزين المؤقت", "مسح الذاكرة المؤقتة", "مسح ذاكرة التخزين المؤقتة", "محو ذاكرة التخزين المؤقتة", "مسح ذاكرة التخزين المؤقّت", "محو الذاكرة المؤقتة", "Vider le cache", "Vider cache", "Effacer le cache"};

    static boolean matches(CharSequence text, Iterable<String> labels) {
        if (text == null) return false;
        String t = text.toString().replace("\u200f", "").replace("\u200e", "").trim();
        for (String l : labels) if (t.equalsIgnoreCase(l)) return true;
        return false;
    }
}
