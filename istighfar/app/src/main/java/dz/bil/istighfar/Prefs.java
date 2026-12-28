package dz.bil.istighfar;

import android.content.Context;
import android.content.SharedPreferences;

final class Prefs {
    static final String TEXT = "أستغفر الله العظيم وأتوب إليه  ✦  أستغفر الله العظيم الذي لا إله إلا هو الحي القيوم وأتوب إليه  ✦  رب اغفر لي وتب علي إنك أنت التواب الرحيم  ✦  ";

    static SharedPreferences of(Context c) {
        return c.getSharedPreferences("bar", Context.MODE_PRIVATE);
    }
}
