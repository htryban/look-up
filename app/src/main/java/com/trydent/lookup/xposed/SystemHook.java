package com.trydent.lookup.xposed;

import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.content.pm.ServiceInfo;
import android.os.Binder;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.UserHandle;
import android.util.Log;

import java.lang.reflect.Constructor;
import java.lang.reflect.Executable;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

import io.github.libxposed.api.XposedInterface;
import io.github.libxposed.api.XposedModule;

/**
 * LSPosed entry point (modern libxposed API 102), scope: system_server.
 *
 * <p>Motorola's framework adds every app of the {@code moto.intent.action.COPY_ACTION} query
 * ({@code ClipboardImpl.queryExtendedCopyActions}) to the text-selection bar, but only system apps.
 * This module lets Look Up pass that check, puts it where Moto Notes' "Add to note" is, and moves
 * "Add to note" into the overflow menu through a relay (broadcast to system_server, which starts
 * the Moto Notes service the way the framework itself would).
 */
public class SystemHook extends XposedModule {
    static final String TAG = "LookUpHook";
    static final String PKG = "com.trydent.lookup";
    static final String COPY_ACTION = "moto.intent.action.COPY_ACTION";
    static final String RELAY_ACTION = "com.trydent.lookup.action.ADD_TO_NOTE";
    static final String RELAY_PERMISSION = "com.trydent.lookup.permission.SYSTEM_RELAY";
    static final ComponentName NOTES = new ComponentName(
            "com.motorola.stylus", "com.motorola.stylus.addtonotes.AddToNoteService");

    private static volatile SystemHook instance;
    private static volatile Context context;
    private static volatile boolean relayReady;
    private static final AtomicBoolean setupStarted = new AtomicBoolean();
    private static volatile Handler handler;

    @Override
    public void onModuleLoaded(ModuleLoadedParam param) {
        instance = this;
    }

    @Override
    public void onSystemServerStarting(SystemServerStartingParam param) {
        try {
            install(param.getClassLoader());
        } catch (Throwable t) {
            log(Log.WARN, TAG, "install failed", t);
        }
    }

    private void install(ClassLoader cl) throws Throwable {
        Class<?> impl = cl.loadClass("com.android.server.clipboard.ClipboardService$ClipboardImpl");
        Class<?> service = cl.loadClass("com.android.server.clipboard.ClipboardService");

        // Optional: keeps the Context early. findContext() falls back to the outer instance.
        try {
            hook(service.getDeclaredConstructor(Context.class))
                    .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                    .intercept(chain -> {
                        Object arg = chain.getArg(0);
                        if (arg instanceof Context) context = (Context) arg;
                        return chain.proceed();
                    });
        } catch (Throwable t) {
            log(Log.WARN, TAG, "constructor hook skipped", t);
        }

        Method isSystemApp = impl.getDeclaredMethod("isSystemApp", PackageManager.class, String.class, int.class);
        hook(isSystemApp)
                .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                .intercept(chain -> PKG.equals(chain.getArg(1)) ? Boolean.TRUE : chain.proceed());

        Method query = impl.getDeclaredMethod("queryExtendedCopyActions", Intent.class, int.class);
        hook(query)
                .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                .intercept(chain -> {
                    Object result = chain.proceed();
                    Object arg = chain.getArg(0);
                    if (result == null || !(arg instanceof Intent)
                            || !COPY_ACTION.equals(((Intent) arg).getAction())) {
                        return result;
                    }
                    return reorder(chain.getThisObject(), result);
                });

        // Callers of isSystemApp: make sure an inlined copy can't skip the hook.
        String[] callers = {"queryExtendedCopyActions", "startExtendedCopyAction", "filterMotoIntent",
                "checkAndSetPrimaryClip"};
        StringBuilder sb = new StringBuilder();
        for (Method m : impl.getDeclaredMethods()) {
            for (String name : callers) {
                if (!m.getName().equals(name)) continue;
                boolean ok = false;
                try {
                    ok = deoptimize((Executable) m);
                } catch (Throwable t) {
                    log(Log.WARN, TAG, "deoptimize failed: " + name, t);
                }
                sb.append(' ').append(name).append('=').append(ok);
            }
        }
        log(Log.INFO, TAG, "clipboard hooks installed; deoptimize:" + sb);
    }

    private static void i(String s) {
        SystemHook h = instance;
        if (h != null) h.log(Log.INFO, TAG, s);
        else Log.i(TAG, s);
    }

    private static void w(String s, Throwable t) {
        SystemHook h = instance;
        if (h != null) h.log(Log.WARN, TAG, s, t);
        else Log.w(TAG, s, t);
    }

    // ---- Reordering the selection bar's list ----

    private static Object reorder(Object impl, Object slice) throws Throwable {
        ensureSetup(impl);
        Class<?> sliceCls = slice.getClass();
        List<?> list = (List<?>) sliceCls.getMethod("getList").invoke(slice);
        if (list == null) return slice;
        List<Object> ours = new ArrayList<>();
        List<Object> others = new ArrayList<>();
        boolean dropNotes = relayReady;
        for (Object o : list) {
            if (o instanceof ResolveInfo) {
                ResolveInfo ri = (ResolveInfo) o;
                if (ri.activityInfo != null && PKG.equals(ri.activityInfo.packageName)) {
                    ours.add(o);
                    continue;
                }
                ServiceInfo si = ri.serviceInfo;
                if (dropNotes && si != null && NOTES.getPackageName().equals(si.packageName)
                        && NOTES.getClassName().equals(si.name)) {
                    continue;
                }
            }
            others.add(o);
        }
        if (ours.isEmpty()) return slice;
        List<Object> all = new ArrayList<>(ours);
        all.addAll(others);
        Constructor<?> c = sliceCls.getConstructor(List.class);
        return c.newInstance(all);
    }

    // ---- One-time setup per boot ----

    /**
     * Once per boot, on the first COPY_ACTION query: enable the aliases and register the relay.
     * Runs synchronously (a few package-manager calls) so that the first bar already has the
     * relay ready; a failed attempt is retried on the next query.
     */
    private static void ensureSetup(Object impl) {
        if (!setupStarted.compareAndSet(false, true)) return;
        long token = Binder.clearCallingIdentity();
        try {
            setup(impl);
        } catch (Throwable t) {
            setupStarted.set(false);
            w("setup failed", t);
        } finally {
            Binder.restoreCallingIdentity(token);
        }
    }

    private static Context findContext(Object impl) {
        Context c = context;
        if (c != null) return c;
        try {
            Field f = impl.getClass().getDeclaredField("this$0");
            f.setAccessible(true);
            Object outer = f.get(impl);
            Method m = outer.getClass().getMethod("getContext");
            m.setAccessible(true);
            c = (Context) m.invoke(outer);
            context = c;
        } catch (Throwable t) {
            w("no context", t);
        }
        return c;
    }

    private static void setup(Object impl) throws Throwable {
        Context ctx = findContext(impl);
        if (ctx == null) throw new IllegalStateException("no context yet");
        PackageManager pm = userContext(ctx, 0).getPackageManager();

        ComponentName bar = new ComponentName(PKG, PKG + ".SelectionBarAlias");
        if (pm.getComponentEnabledSetting(bar) != PackageManager.COMPONENT_ENABLED_STATE_ENABLED) {
            pm.setComponentEnabledSetting(bar, PackageManager.COMPONENT_ENABLED_STATE_ENABLED,
                    PackageManager.DONT_KILL_APP);
            i("enabled SelectionBarAlias");
        }

        boolean notes = false;
        try {
            notes = pm.getServiceInfo(NOTES, PackageManager.MATCH_DISABLED_COMPONENTS) != null;
        } catch (PackageManager.NameNotFoundException e) {
            // Moto Notes isn't installed.
        }
        if (!notes) {
            i("Moto Notes not found; Add to note stays in the bar");
            return;
        }
        ComponentName alias = new ComponentName(PKG, PKG + ".AddToNoteAlias");
        if (pm.getComponentEnabledSetting(alias) != PackageManager.COMPONENT_ENABLED_STATE_ENABLED) {
            pm.setComponentEnabledSetting(alias, PackageManager.COMPONENT_ENABLED_STATE_ENABLED,
                    PackageManager.DONT_KILL_APP);
            i("enabled AddToNoteAlias");
        }
        Handler h = handler;
        if (h == null) {
            HandlerThread thread = new HandlerThread("LookUpHook");
            thread.start();
            h = new Handler(thread.getLooper());
            handler = h;
        }
        BroadcastReceiver receiver = new BroadcastReceiver() {
            @Override
            public void onReceive(Context c, Intent intent) {
                relay(ctx, this, intent);
            }
        };
        ctx.registerReceiver(receiver, new IntentFilter(RELAY_ACTION), RELAY_PERMISSION, h,
                Context.RECEIVER_EXPORTED);
        relayReady = true;
        i("Add to note relay ready");
    }

    /** UserHandle.of(int) and createContextAsUser are hidden, so it goes through reflection. */
    private static Context userContext(Context ctx, int userId) throws Exception {
        UserHandle uh = (UserHandle) UserHandle.class.getMethod("of", int.class).invoke(null, userId);
        return (Context) Context.class.getMethod("createContextAsUser", UserHandle.class, int.class).invoke(ctx, uh, 0);
    }

    private static void relay(Context ctx, BroadcastReceiver r, Intent in) {
        String text = in.getStringExtra("action_text");
        if (text == null || text.trim().isEmpty()) {
            r.setResultCode(0);
            return;
        }
        long token = Binder.clearCallingIdentity();
        try {
            int userId = 0;
            try {
                userId = (Integer) BroadcastReceiver.class.getMethod("getSendingUserId").invoke(r);
            } catch (Throwable ignored) {
                // Hidden API unavailable: user 0.
            }
            Intent start = new Intent(COPY_ACTION).setComponent(NOTES)
                    .putExtra("action_text", text)
                    .putExtra("text_editable", false)
                    .putExtra("moto.intent.extra.EXTENDED_COPY_ACTION_TYPE", 2);
            userContext(ctx, userId).startService(start);
            r.setResultCode(1);
        } catch (Throwable t) {
            w("relay failed", t);
            r.setResultCode(0);
        } finally {
            Binder.restoreCallingIdentity(token);
        }
    }
}
