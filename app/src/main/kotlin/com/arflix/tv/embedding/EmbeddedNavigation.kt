package com.arflix.tv.embedding

import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import androidx.lifecycle.viewmodel.compose.viewModel

/** Null in ordinary ARVIO builds; supplied only by the in-activity host. */
val LocalEmbeddedTv = staticCompositionLocalOf<(() -> Unit)?> { null }
val LocalEmbeddedViewModelFactory = staticCompositionLocalOf<ViewModelProvider.Factory?> { null }

@Composable
inline fun <reified VM : ViewModel> arvioViewModel(
    viewModelStoreOwner: ViewModelStoreOwner = checkNotNull(LocalViewModelStoreOwner.current),
    key: String? = null,
): VM {
    val embeddedFactory = LocalEmbeddedViewModelFactory.current
    return if (embeddedFactory == null) {
        androidx.hilt.navigation.compose.hiltViewModel(viewModelStoreOwner, key)
    } else {
        viewModel(viewModelStoreOwner = viewModelStoreOwner, key = key, factory = embeddedFactory)
    }
}
