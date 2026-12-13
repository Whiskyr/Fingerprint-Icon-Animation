package io.github.fpiconanim;

import android.content.Context;
import android.view.View;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.ConcurrentHashMap;

import de.robv.android.xposed.IXposedHookLoadPackage;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XC_MethodReplacement;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;
import de.robv.android.xposed.callbacks.XC_LoadPackage;

public class MainHook implements IXposedHookLoadPackage {

    private static final String TAG = "FpIconAnim";
    private static final String PKG = "com.samsung.android.biometrics.app.setting";

    private static final int LINE_DELAY = 2;
    private static final int LINE_LENGTH = 30;

    private static final ConcurrentHashMap<String, String> CACHE = new ConcurrentHashMap<>();

    @Override
    public void handleLoadPackage(XC_LoadPackage.LoadPackageParam lpparam) {
        if ("android".equals(lpparam.packageName)) {
            hookRootCheck(lpparam);
            return;
        }
        if (!PKG.equals(lpparam.packageName)) return;
        hookShowSensorIcon(lpparam);
        hookLottie(lpparam);
    }

    // Samsung's secure storage refuses to work if StorageManagerService thinks the
    // phone is rooted. Make that check always say "not rooted".
    private static void hookRootCheck(XC_LoadPackage.LoadPackageParam lpparam) {
        try {
            XposedHelpers.findAndHookMethod(
                    "com.android.server.StorageManagerService",
                    lpparam.classLoader, "isRootedDevice",
                    XC_MethodReplacement.returnConstant(Boolean.FALSE));
            XposedBridge.log(TAG + ": isRootedDevice hook installed");
        } catch (Throwable t) {
            XposedBridge.log(TAG + ": isRootedDevice hook failed: " + t);
        }
    }

    private static void hookShowSensorIcon(XC_LoadPackage.LoadPackageParam lpparam) {
        try {
            XposedHelpers.findAndHookMethod(
                    "com.samsung.android.biometrics.app.setting.fingerprint.UdfpsKeyguardClient",
                    lpparam.classLoader, "showSensorIcon", boolean.class,
                    new XC_MethodHook() {
                        @Override
                        protected void beforeHookedMethod(MethodHookParam param) {
                            param.args[0] = true;
                        }
                    });
            XposedBridge.log(TAG + ": showSensorIcon hook installed");
        } catch (Throwable t) {
            XposedBridge.log(TAG + ": showSensorIcon hook failed: " + t);
        }
    }

    private static void hookLottie(XC_LoadPackage.LoadPackageParam lpparam) {
        try {
            Class<?> lav = XposedHelpers.findClass(
                    "com.airbnb.lottie.LottieAnimationView", lpparam.classLoader);
            XposedHelpers.findAndHookMethod(lav, "setAnimation", String.class,
                    new XC_MethodHook() {
                        @Override
                        protected void beforeHookedMethod(MethodHookParam param) {
                            try {
                                String name = (String) param.args[0];
                                if (name == null
                                        || !name.matches("ic_fingerprint_(dark|light)_theme(_non_alpha)?\\.json")) {
                                    return;
                                }
                                Context ctx = ((View) param.thisObject).getContext();
                                String json = build(ctx, name);
                                if (json == null) return;
                                XposedHelpers.callMethod(param.thisObject, "setAnimationFromJson",
                                        json, "fpline:" + name);
                                param.setResult(null);
                            } catch (Throwable t) {
                                XposedBridge.log(TAG + ": replace failed: " + t);
                            }
                        }
                    });
            XposedBridge.log(TAG + ": lottie hook installed");
        } catch (Throwable t) {
            XposedBridge.log(TAG + ": lottie hook failed: " + t);
        }
    }

    private static String build(Context ctx, String name) {
        String cached = CACHE.get(name);
        if (cached != null) return cached;
        try {
            InputStream is = ctx.getAssets().open(name);
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            byte[] buf = new byte[4096];
            int n;
            while ((n = is.read(buf)) > 0) bos.write(buf, 0, n);
            is.close();

            JSONObject root = new JSONObject(new String(bos.toByteArray(), StandardCharsets.UTF_8));
            JSONObject layer = root.getJSONArray("layers").getJSONObject(0);

            JSONObject ks = layer.getJSONObject("ks");
            JSONObject o = ks.optJSONObject("o");
            if (o != null && o.optInt("a") == 1) {
                ks.put("o", new JSONObject().put("a", 0).put("k", 75).put("ix", 11));
            }

            JSONObject group = layer.getJSONArray("shapes").getJSONObject(0);
            JSONArray items = group.getJSONArray("it");
            JSONObject stroke = null;
            JSONObject transform = null;
            JSONArray paths = new JSONArray();
            for (int i = 0; i < items.length(); i++) {
                JSONObject it = items.getJSONObject(i);
                String ty = it.optString("ty");
                if ("sh".equals(ty)) paths.put(it);
                else if ("st".equals(ty)) stroke = it;
                else if ("tr".equals(ty)) transform = it;
            }
            if (stroke == null || transform == null || paths.length() == 0) return null;

            JSONArray newShapes = new JSONArray();
            for (int i = 0; i < paths.length(); i++) {
                int d = i * LINE_DELAY;
                JSONObject first = new JSONObject()
                        .put("i", new JSONObject().put("x", new JSONArray().put(0.3))
                                .put("y", new JSONArray().put(1)))
                        .put("o", new JSONObject().put("x", new JSONArray().put(0.2))
                                .put("y", new JSONArray().put(0)))
                        .put("t", d)
                        .put("s", new JSONArray().put(0));
                JSONObject last = new JSONObject()
                        .put("t", d + LINE_LENGTH)
                        .put("s", new JSONArray().put(100));
                JSONObject trim = new JSONObject()
                        .put("ty", "tm")
                        .put("nm", "Trim")
                        .put("s", new JSONObject().put("a", 0).put("k", 0))
                        .put("e", new JSONObject().put("a", 1)
                                .put("k", new JSONArray().put(first).put(last)))
                        .put("o", new JSONObject().put("a", 0).put("k", 0))
                        .put("m", 1);
                JSONArray it = new JSONArray()
                        .put(paths.getJSONObject(i))
                        .put(trim)
                        .put(new JSONObject(stroke.toString()))
                        .put(new JSONObject(transform.toString()));
                newShapes.put(new JSONObject().put("ty", "gr").put("nm", "line" + i).put("it", it));
            }
            layer.put("shapes", newShapes);

            String result = root.toString();
            CACHE.put(name, result);
            return result;
        } catch (Throwable t) {
            XposedBridge.log(TAG + ": build failed for " + name + ": " + t);
            return null;
        }
    }
}
