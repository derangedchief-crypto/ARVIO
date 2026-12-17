package com.arvio.mergeproof;

import android.content.Context;
import java.lang.reflect.*;
import java.util.ArrayList;
import java.util.concurrent.*;

/**
 * Read through the player's bundled SQLite/Room pool. Opening its live files
 * with Android's different SQLite library can disturb process-wide file locks.
 */
public final class NativePlayerDatabase {
    public static String[][] query(Context context, boolean programmes, String sql, String[] parameters) throws Exception {
        if (!sql.startsWith("SELECT ")) throw new IllegalArgumentException("Read-only query required");
        ClassLoader loader = context.getClassLoader();
        Class<?> dbType = loader.loadClass("ar.tvplayer.core.data.database." +
            (programmes ? "TvgProgramsDatabase" : "TvPlayerDatabase"));
        Object companion = dbType.getField("ᵱᵽʡᵚ").get(null);
        Object database = companion.getClass().getMethod(programmes ? "ᵶᵥᵝ" : "ᵱᵽʡᵚ").invoke(companion);
        Class<?> function = loader.loadClass("ʾᵰ");
        Object block = Proxy.newProxyInstance(loader, new Class<?>[]{function}, (proxy, method, args) -> {
            if (method.getDeclaringClass() == Object.class) {
                if (method.getName().equals("hashCode")) return System.identityHashCode(proxy);
                if (method.getName().equals("equals")) return proxy == args[0];
                return "HubPlayerQuery";
            }
            Class<?> connectionType = loader.loadClass("ˑˀˏ");
            Class<?> statementType = loader.loadClass("ᵯːᵞᵘ");
            Object statement = connectionType.getMethod("ˁᵺˈ", String.class).invoke(args[0], sql);
            try {
                for (int i = 0; i < parameters.length; i++)
                    statementType.getMethod("ᵨᵼⁱ", int.class, String.class).invoke(statement, i + 1, parameters[i]);
                int count = (Integer) statementType.getMethod("getColumnCount").invoke(statement);
                ArrayList<String[]> rows = new ArrayList<>();
                while ((Boolean) statementType.getMethod("ᵡᵶ").invoke(statement)) {
                    String[] row = new String[count];
                    for (int i = 0; i < count; i++)
                        if (!(Boolean) statementType.getMethod("isNull", int.class).invoke(statement, i))
                            row[i] = (String) statementType.getMethod("ˊᵡᵗʨ", int.class).invoke(statement, i);
                    rows.add(row);
                }
                return rows.toArray(new String[rows.size()][]);
            } finally { ((AutoCloseable) statement).close(); }
        });
        return (String[][]) await(loader, continuation -> {
            // The optimized public wrapper narrows Function2 to SuspendLambda.
            // Use its native coroutine body, retaining Room's own context/pool.
            Class<?> continuationType = loader.loadClass("ᵙˊ");
            Class<?> databaseType = loader.loadClass("ᵪᵖᵯ");
            Object nativeBlock = loader.loadClass("ʿᵬˑˎ").getConstructor(continuationType, function,
                databaseType, boolean.class, boolean.class)
                .newInstance(continuation, block, database, true, false);
            Object roomContext = loader.loadClass("ᵗʓ").getMethod("ᵟᵹᵙ", databaseType,
                loader.loadClass("ᵥːᵻٴ")).invoke(null, database, nativeBlock);
            return loader.loadClass("ᵲᵧˇ").getMethod("ᵠˏˏ", loader.loadClass("ᵩᵖᵥ"), function,
                continuationType).invoke(null, roomContext, nativeBlock, continuation);
        });
    }

    interface SuspendCall { Object invoke(Object continuation) throws Exception; }
    static Object await(ClassLoader loader, SuspendCall call) throws Exception {
        CountDownLatch latch = new CountDownLatch(1);
        Object[] value = {null};
        Object dispatcher = loader.loadClass("ˏˀᵨ").getField("ᵜᵪʾ").get(null);
        Object continuation = Proxy.newProxyInstance(loader, new Class<?>[]{loader.loadClass("ᵙˊ")}, (proxy, method, args) -> {
            if (method.getName().equals("ᵮᵣᵗˈ")) return dispatcher;
            if (method.getName().equals("ᵨᵣ")) { value[0] = args[0]; latch.countDown(); return null; }
            if (method.getName().equals("hashCode")) return System.identityHashCode(proxy);
            if (method.getName().equals("equals")) return proxy == args[0];
            return "HubPlayerContinuation";
        });
        Object result = call.invoke(continuation);
        Object suspended = loader.loadClass("ʽˌᵟ").getField("ˌᴵ").get(null);
        if (result == suspended) {
            if (!latch.await(60, TimeUnit.SECONDS)) throw new IllegalStateException("Player database operation timed out");
            result = value[0];
        }
        loader.loadClass("ᵟˌᵫ").getMethod("ˊˌˊ", Object.class).invoke(null, result);
        return result;
    }
}
