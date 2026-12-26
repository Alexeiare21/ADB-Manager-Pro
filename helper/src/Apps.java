import android.content.Context;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.drawable.Drawable;
import android.os.Looper;
import android.util.Base64;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.PrintStream;
import java.util.List;

/**
 * Se ejecuta en el equipo con app_process y permisos de shell: lee nombre, versión, tamaño e icono
 * de las apps, que `pm list packages` no da. No se instala ni queda residente.
 */
public class Apps {
    public static void main(String[] args) throws Exception {
        Looper.prepareMainLooper();
        Class<?> at = Class.forName("android.app.ActivityThread");
        Object thread = at.getMethod("systemMain").invoke(null);
        Context c = (Context) at.getMethod("getSystemContext").invoke(thread);
        PackageManager pm = c.getPackageManager();
        PrintStream out = new PrintStream(System.out, false, "UTF-8");
        if (args.length > 0 && args[0].equals("iconos")) {
            for (int i = 1; i < args.length; i++) {
                try { out.println(args[i] + "\t" + icon(pm, args[i])); } catch (Throwable e) { out.println(args[i] + "\t"); }
                out.flush();
            }
        } else {
            for (PackageInfo p : pm.getInstalledPackages(PackageManager.MATCH_DISABLED_COMPONENTS)) {
                ApplicationInfo a = p.applicationInfo;
                if (a == null) continue;
                String label;
                try { label = String.valueOf(a.loadLabel(pm)); } catch (Throwable e) { label = p.packageName; }
                long size = a.sourceDir == null ? 0 : new File(a.sourceDir).length();
                if (a.splitSourceDirs != null) for (String s : a.splitSourceDirs) size += new File(s).length();
                out.println("app\t" + p.packageName + "\t" + label.replaceAll("[\\t\\r\\n]+", " ") + "\t" + p.versionName + "\t" + p.versionCode
                    + "\t" + ((a.flags & ApplicationInfo.FLAG_SYSTEM) != 0) + "\t" + a.enabled + "\t" + size + "\t" + p.lastUpdateTime
                    + "\t" + launch(pm, p.packageName) + "\t" + a.targetSdkVersion);
            }
        }
        out.flush();
        System.exit(0);
    }

    static String launch(PackageManager pm, String pkg) {
        for (String cat : new String[] {"android.intent.category.LEANBACK_LAUNCHER", Intent.CATEGORY_LAUNCHER}) {
            try {
                List<ResolveInfo> l = pm.queryIntentActivities(new Intent(Intent.ACTION_MAIN).addCategory(cat).setPackage(pkg), 0);
                if (l != null && !l.isEmpty()) return l.get(0).activityInfo.packageName + "/" + l.get(0).activityInfo.name;
            } catch (Throwable ignored) { }
        }
        return "";
    }

    static String icon(PackageManager pm, String pkg) throws Exception {
        Drawable d = pm.getApplicationIcon(pkg);
        Bitmap b = Bitmap.createBitmap(96, 96, Bitmap.Config.ARGB_8888);
        d.setBounds(0, 0, 96, 96);
        d.draw(new Canvas(b));
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        b.compress(Bitmap.CompressFormat.PNG, 100, o);
        return Base64.encodeToString(o.toByteArray(), Base64.NO_WRAP);
    }
}
