# Il receiver e le activity sono referenziati dal manifest: R8 li conserva già.

# SharedPreferences tiene i listener solo con riferimenti deboli: questo campo li tiene vivi.
# R8 lo toglierebbe perché non viene mai letto e l'app dello studente non riceverebbe più avvisi.
-keepclassmembers class org.eduwisp.dpc.student.StudentBridgeProvider {
    private android.content.SharedPreferences$OnSharedPreferenceChangeListener listener;
}
