package dagger.hilt.android.internal.managers;

import android.app.Activity;
import android.app.Application;
import androidx.lifecycle.viewmodel.CreationExtras;
import dagger.hilt.EntryPoints;
import dagger.hilt.android.components.ActivityComponent;
import dagger.hilt.android.components.ActivityRetainedComponent;
import dagger.hilt.android.internal.lifecycle.RetainedLifecycleImpl;

/** Explicit lifecycle ownership for the pinned Hilt 2.59 embedded runtime. */
public final class EmbeddedComponents implements AutoCloseable {
    private final ActivityRetainedComponent retained;
    private final SavedStateHandleHolder savedState;
    private final ActivityComponent component;
    private boolean closed;

    public EmbeddedComponents(Application app, Activity host, CreationExtras extras) {
        savedState = new SavedStateHandleHolder(extras);
        retained = EntryPoints.get(app,
            ActivityRetainedComponentManager.ActivityRetainedComponentBuilderEntryPoint.class)
            .retainedComponentBuilder().savedStateHandleHolder(savedState).build();
        component = EntryPoints.get(retained,
            ActivityComponentManager.ActivityComponentBuilderEntryPoint.class)
            .activityComponentBuilder().activity(host).build();
    }
    public ActivityComponent getActivityComponent() { return component; }
    @Override public void close() {
        if (closed) return;
        closed = true;
        savedState.clear();
        ((RetainedLifecycleImpl) EntryPoints.get(retained,
            ActivityRetainedComponentManager.ActivityRetainedLifecycleEntryPoint.class)
            .getActivityRetainedLifecycle()).dispatchOnCleared();
    }
}
