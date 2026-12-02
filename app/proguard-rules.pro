# Shizuku создаёт UserService по ComponentName и вызывает Context-конструктор рефлексивно.
-keep class com.krayapp.duopress.platform.ShortcutUserService {
    public <init>(android.content.Context);
}
