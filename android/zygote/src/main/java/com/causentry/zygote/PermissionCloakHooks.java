package com.causentry.zygote;

import android.content.pm.PackageManager;
import android.os.Binder;
import android.util.Log;

import com.v7878.unsafe.Reflection;
import com.v7878.unsafe.invoke.EmulatedStackFrame;
import com.v7878.unsafe.invoke.Transformers;
import com.v7878.vmtools.HookTransformer;
import com.v7878.vmtools.Hooks;

import java.lang.reflect.Executable;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.HashSet;
import java.util.Set;

/**
 * Per-caller-UID cloaking for ActivityManager/PermissionManager/PermissionService
 * UID and package permission checks (closes UID permission visibility probing).
 */
final class PermissionCloakHooks {
    private static final String TAG = "CausentryZygote";

    private PermissionCloakHooks() {}

    static int install(ClassLoader loader) {
        int installed = 0;

        installed += hookUidIntCheck(
                loader,
                "com.android.server.am.ActivityManagerService",
                "checkPermission",
                (params, ret) -> ret == int.class
                        && params.length >= 3
                        && params[0] == String.class
                        && params[1] == int.class
                        && params[2] == int.class
                        ? 2 : -1,
                PackageManager.PERMISSION_DENIED);

        installed += hookUidIntCheck(
                loader,
                "com.android.server.am.ActivityManagerService",
                "checkPermissionForDevice",
                (params, ret) -> ret == int.class
                        && params.length >= 4
                        && params[0] == String.class
                        && params[1] == int.class
                        && params[2] == int.class
                        ? 2 : -1,
                PackageManager.PERMISSION_DENIED);

        installed += hookUidIntCheck(
                loader,
                "com.android.server.am.ActivityManagerService$PermissionController",
                "checkPermission",
                (params, ret) -> ret == boolean.class
                        && params.length >= 3
                        && params[0] == String.class
                        && params[1] == int.class
                        && params[2] == int.class
                        ? 2 : -1,
                Boolean.FALSE);

        installed += hookUidIntCheck(
                loader,
                "com.android.server.pm.permission.PermissionManagerService",
                "checkUidPermission",
                PermissionCloakHooks::resolveCheckUidPermissionUidIndex,
                PackageManager.PERMISSION_DENIED);

        installed += hookPkgCheck(
                loader,
                "com.android.server.pm.permission.PermissionManagerService",
                "checkPermission",
                0);

        installed += hookUidIntCheck(
                loader,
                "com.android.server.permission.access.permission.PermissionService",
                "checkUidPermission",
                PermissionCloakHooks::resolveCheckUidPermissionUidIndex,
                PackageManager.PERMISSION_DENIED);

        installed += hookPkgCheck(
                loader,
                "com.android.server.permission.access.permission.PermissionService",
                "checkPermission",
                0);

        installed += hookUidIntCheck(
                loader,
                "com.android.server.pm.permission.PermissionManagerServiceImpl",
                "checkUidPermission",
                PermissionCloakHooks::resolveCheckUidPermissionUidIndex,
                PackageManager.PERMISSION_DENIED);

        installed += hookPkgCheck(
                loader,
                "com.android.server.pm.permission.PermissionManagerServiceImpl",
                "checkPermission",
                0);

        installed += hookUidIntCheck(
                loader,
                "com.android.server.pm.PackageManagerService$IPackageManagerImpl",
                "checkUidPermission",
                (params, ret) -> ret == int.class
                        && params.length >= 2
                        && params[0] == String.class
                        && params[1] == int.class
                        ? 1 : -1,
                PackageManager.PERMISSION_DENIED);

        installed += hookPkgCheck(
                loader,
                "com.android.server.pm.PackageManagerService$IPackageManagerImpl",
                "checkPermission",
                1);

        Log.i(TAG, "permission cloak hooks=" + installed);
        return installed;
    }

    private static int resolveCheckUidPermissionUidIndex(Class<?>[] params, Class<?> ret) {
        if (ret != int.class || params.length < 2) return -1;
        if (params[0] == int.class && params[1] == String.class) return 0;
        if (params[0] == String.class && params[1] == int.class) return 1;
        return -1;
    }

    private static int hookUidIntCheck(
            ClassLoader loader,
            String className,
            String methodName,
            UidIndexResolver resolver,
            Object deniedValue
    ) {
        int installed = 0;
        try {
            Class<?> clazz = Class.forName(className, true, loader);
            Set<Executable> seen = new HashSet<>();
            for (Class<?> cursor = clazz; cursor != null; cursor = cursor.getSuperclass()) {
                for (Executable exe : Reflection.getHiddenExecutables(cursor)) {
                    if (!(exe instanceof Method) || !methodName.equals(exe.getName()) || !seen.add(exe)) {
                        continue;
                    }
                    Method method = (Method) exe;
                    int paramIdx = resolver.resolve(method.getParameterTypes(), method.getReturnType());
                    if (paramIdx < 0) continue;

                    final int uidFrameIdx = paramIdx + (Modifier.isStatic(method.getModifiers()) ? 0 : 1);
                    HookTransformer transformer = (original, frame) -> {
                        int callerUid = Binder.getCallingUid();
                        int queriedUid = frame.accessor().getInt(uidFrameIdx);
                        if (CloakPolicy.hidesUid(callerUid, queriedUid)) {
                            frame.accessor().setValue(EmulatedStackFrame.RETURN_VALUE_IDX, deniedValue);
                            return;
                        }
                        Transformers.invokeExactNoChecks(original, frame);
                    };
                    try {
                        Hooks.hook(method, Hooks.EntryPointType.DIRECT, transformer, Hooks.EntryPointType.DIRECT);
                        installed++;
                    } catch (Throwable err) {
                        Log.w(TAG, "permission uid hook failed " + method, err);
                    }
                }
            }
        } catch (Throwable ignored) {
            // Class may not exist on all Android API levels / OEM builds.
        }
        return installed;
    }

    private static int hookPkgCheck(
            ClassLoader loader,
            String className,
            String methodName,
            int primaryPkgParamIdx
    ) {
        int installed = 0;
        try {
            Class<?> clazz = Class.forName(className, true, loader);
            Set<Executable> seen = new HashSet<>();
            for (Class<?> cursor = clazz; cursor != null; cursor = cursor.getSuperclass()) {
                for (Executable exe : Reflection.getHiddenExecutables(cursor)) {
                    if (!(exe instanceof Method) || !methodName.equals(exe.getName()) || !seen.add(exe)) {
                        continue;
                    }
                    Method method = (Method) exe;
                    if (method.getReturnType() != int.class) continue;
                    Class<?>[] params = method.getParameterTypes();
                    if (params.length <= primaryPkgParamIdx || params[primaryPkgParamIdx] != String.class) {
                        continue;
                    }

                    final int offset = Modifier.isStatic(method.getModifiers()) ? 0 : 1;
                    final int primaryFrameIdx = primaryPkgParamIdx + offset;
                    final int secondaryFrameIdx = (primaryPkgParamIdx == 0 && params.length >= 2 && params[1] == String.class)
                            ? (1 + offset) : -1;

                    HookTransformer transformer = (original, frame) -> {
                        int callerUid = Binder.getCallingUid();
                        if (CloakPolicy.hasHiddenPackages(callerUid)) {
                            Object primaryRaw = frame.accessor().getReference(primaryFrameIdx);
                            String primaryPkg = (primaryRaw instanceof String) ? (String) primaryRaw : null;
                            if (CloakPolicy.hides(callerUid, primaryPkg)) {
                                frame.accessor().setValue(EmulatedStackFrame.RETURN_VALUE_IDX,
                                        PackageManager.PERMISSION_DENIED);
                                return;
                            }
                            if (secondaryFrameIdx >= 0) {
                                Object secondaryRaw = frame.accessor().getReference(secondaryFrameIdx);
                                String secondaryPkg = (secondaryRaw instanceof String) ? (String) secondaryRaw : null;
                                if (CloakPolicy.hides(callerUid, secondaryPkg)) {
                                    frame.accessor().setValue(EmulatedStackFrame.RETURN_VALUE_IDX,
                                            PackageManager.PERMISSION_DENIED);
                                    return;
                                }
                            }
                        }
                        Transformers.invokeExactNoChecks(original, frame);
                    };
                    try {
                        Hooks.hook(method, Hooks.EntryPointType.DIRECT, transformer, Hooks.EntryPointType.DIRECT);
                        installed++;
                    } catch (Throwable err) {
                        Log.w(TAG, "permission pkg hook failed " + method, err);
                    }
                }
            }
        } catch (Throwable ignored) {
            // Class may not exist on all Android API levels / OEM builds.
        }
        return installed;
    }

    private interface UidIndexResolver {
        int resolve(Class<?>[] params, Class<?> returnType);
    }
}
