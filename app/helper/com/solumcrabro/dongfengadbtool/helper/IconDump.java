package com.solumcrabro.dongfengadbtool.helper;

import android.content.pm.ApplicationInfo;
import android.content.res.AssetManager;
import android.content.res.Resources;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.drawable.Drawable;
import android.os.IBinder;
import android.util.Base64;
import android.util.DisplayMetrics;

import java.io.ByteArrayOutputStream;
import java.io.FileOutputStream;
import java.io.FileDescriptor;
import java.io.PrintStream;
import java.lang.reflect.Method;

/**
 * Runs on the head unit via {@code app_process} and prints {@code package\tlabel\tbase64 PNG icon} per argument,
 * so icons never require pulling whole APKs to the phone. Uses only reflection for hidden APIs.
 *
 * Usage: app_process / com.solumcrabro.dongfengadbtool.helper.IconDump SIZE_PX PACKAGE...
 */
@SuppressWarnings("deprecation")
public final class IconDump {
    private static final int DENSITY = DisplayMetrics.DENSITY_XHIGH;

    public static void main(String[] args) throws Exception {
        PrintStream out = new PrintStream(new FileOutputStream(FileDescriptor.out), true, "UTF-8");
        int size = Integer.parseInt(args[0]);
        Object pm = packageManager();
        Method getInfo = findGetApplicationInfo(pm);
        Resources system = Resources.getSystem();
        for (int i = 1; i < args.length; i++) {
            String pkg = args[i];
            try {
                ApplicationInfo ai = (ApplicationInfo) getInfo.invoke(pm, pkg, flags(getInfo), 0);
                if (ai == null) {
                    out.println(pkg + "\t\t");
                    continue;
                }
                Resources res = resourcesFor(ai, system);
                String label = "";
                if (ai.labelRes != 0) label = String.valueOf(res.getText(ai.labelRes));
                else if (ai.nonLocalizedLabel != null) label = ai.nonLocalizedLabel.toString();
                Drawable icon = ai.icon != 0
                        ? res.getDrawableForDensity(ai.icon, DENSITY, null)
                        : system.getDrawableForDensity(android.R.drawable.sym_def_app_icon, DENSITY, null);
                out.println(pkg + "\t" + label.replaceAll("[\\t\\r\\n]+", " ").trim() + "\t" + png(icon, size));
            } catch (Throwable t) {
                out.println(pkg + "\t\t");
            }
        }
    }

    private static Object packageManager() throws Exception {
        Method getService = Class.forName("android.os.ServiceManager").getMethod("getService", String.class);
        IBinder binder = (IBinder) getService.invoke(null, "package");
        Method asInterface = Class.forName("android.content.pm.IPackageManager$Stub").getMethod("asInterface", IBinder.class);
        return asInterface.invoke(null, binder);
    }

    /** getApplicationInfo(String, int|long flags, int userId); the flags type changed to long in Android 13. */
    private static Method findGetApplicationInfo(Object pm) throws NoSuchMethodException {
        for (Method m : pm.getClass().getMethods()) {
            Class<?>[] p = m.getParameterTypes();
            if (m.getName().equals("getApplicationInfo") && p.length == 3 && p[0] == String.class && p[2] == int.class) {
                return m;
            }
        }
        throw new NoSuchMethodException("getApplicationInfo");
    }

    private static Object flags(Method m) {
        return m.getParameterTypes()[1] == long.class ? (Object) 0L : (Object) 0;
    }

    private static Resources resourcesFor(ApplicationInfo ai, Resources system) throws Exception {
        AssetManager am = AssetManager.class.getConstructor().newInstance();
        Method add = AssetManager.class.getMethod("addAssetPath", String.class);
        add.invoke(am, ai.sourceDir);
        if (ai.splitSourceDirs != null) for (String split : ai.splitSourceDirs) add.invoke(am, split);
        DisplayMetrics dm = new DisplayMetrics();
        dm.setTo(system.getDisplayMetrics());
        dm.densityDpi = DENSITY;
        dm.density = DENSITY / 160f;
        return new Resources(am, dm, system.getConfiguration());
    }

    private static String png(Drawable d, int size) {
        Bitmap bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
        d.setBounds(0, 0, size, size);
        d.draw(new Canvas(bmp));
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        bmp.compress(Bitmap.CompressFormat.PNG, 100, bytes);
        bmp.recycle();
        return Base64.encodeToString(bytes.toByteArray(), Base64.NO_WRAP);
    }
}
