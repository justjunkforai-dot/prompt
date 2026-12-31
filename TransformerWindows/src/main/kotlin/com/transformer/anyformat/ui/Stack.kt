package com.transformer.anyformat.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Modifier
import androidx.activity.compose.BackHandler

/** Steps inside of a page, like the folders of an archive. They change as quietly as pages do, see [Pages]. The one below stays as it was. */
@Composable fun <T : Any> Stack(path: List<T>, modifier: Modifier = Modifier, pop: () -> Unit, root: @Composable () -> Unit, page: @Composable (T) -> Unit) {
    val holder = rememberSaveableStateHolder()
    var before by remember { mutableIntStateOf(path.size) }
    val back = path.size < before
    LaunchedEffect(path.size) { for (n in path.size + 1..before) holder.removeState(n); before = path.size }
    BackHandler(path.isNotEmpty(), pop)
    AnimatedContent(path.size to path.lastOrNull(), modifier.fillMaxSize(), transitionSpec = { turns(back, false) }, contentKey = { it.first }, label = "stack") { (depth, item) ->
        holder.SaveableStateProvider(depth) { if (item == null) root() else page(item) }
    }
}
