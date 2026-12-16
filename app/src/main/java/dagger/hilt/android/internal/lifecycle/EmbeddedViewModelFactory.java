package dagger.hilt.android.internal.lifecycle;

import androidx.lifecycle.ViewModelProvider;
import dagger.hilt.EntryPoints;
import dagger.hilt.android.components.ActivityComponent;

/** Adapter for the pinned Hilt 2.59 runtime and an explicitly owned component. */
public final class EmbeddedViewModelFactory {
    private EmbeddedViewModelFactory() {}
    public static ViewModelProvider.Factory create(ActivityComponent component) {
        HiltViewModelFactory.ActivityCreatorEntryPoint entry =
            EntryPoints.get(component, HiltViewModelFactory.ActivityCreatorEntryPoint.class);
        return new HiltViewModelFactory(entry.getViewModelKeys(),
            new ViewModelProvider.NewInstanceFactory(), entry.getViewModelComponentBuilder());
    }
}
