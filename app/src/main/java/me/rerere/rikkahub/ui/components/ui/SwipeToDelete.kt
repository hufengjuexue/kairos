package me.rerere.rikkahub.ui.components.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import me.rerere.hugeicons.HugeIcons
import me.rerere.hugeicons.stroke.Delete01
import me.rerere.rikkahub.R

/**
 * 列表 item 向左滑动删除。
 *
 * 滑到底立即调用 [onDelete]，不做确认，调用方应提供撤销（如 Snackbar）。
 * [shape] 传 item 自身的形状，删除背景才能和 item 对齐。
 * 删除入口仍应在 [ItemActionMenu] 里保留一份，滑动不是唯一途径。
 */
@Composable
fun SwipeToDelete(
    onDelete: () -> Unit,
    modifier: Modifier = Modifier,
    shape: Shape = MaterialTheme.shapes.large,
    content: @Composable RowScope.() -> Unit,
) {
    val dismissState = rememberSwipeToDismissBoxState(initialValue = SwipeToDismissBoxValue.Settled)
    val currentOnDelete by rememberUpdatedState(onDelete)
    // 非 saveable 门卫：防止 LazyColumn 撤销恢复同 key item 时，SaveableStateHolder 还原旧的 EndToStart 瞬间再次触发删除
    var ready by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        if (dismissState.currentValue != SwipeToDismissBoxValue.Settled ||
            dismissState.settledValue != SwipeToDismissBoxValue.Settled
        ) {
            dismissState.snapTo(SwipeToDismissBoxValue.Settled)
        }
        ready = true
    }

    // 用 settledValue 而不是 currentValue，后者在动画途中就会变，会把这个 effect 提前取消
    LaunchedEffect(ready, dismissState.settledValue) {
        if (ready && dismissState.settledValue == SwipeToDismissBoxValue.EndToStart) {
            currentOnDelete()
        }
    }

    SwipeToDismissBox(
        state = dismissState,
        enableDismissFromStartToEnd = false,
        modifier = modifier,
        backgroundContent = {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(MaterialTheme.colorScheme.errorContainer, shape)
                    .padding(horizontal = 20.dp),
                contentAlignment = Alignment.CenterEnd,
            ) {
                Icon(
                    imageVector = HugeIcons.Delete01,
                    contentDescription = stringResource(R.string.delete),
                    tint = MaterialTheme.colorScheme.onErrorContainer,
                )
            }
        },
        content = content,
    )
}
