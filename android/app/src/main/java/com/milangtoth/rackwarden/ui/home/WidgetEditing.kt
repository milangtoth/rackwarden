package com.milangtoth.rackwarden.ui.home

import android.provider.Settings
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.StartOffset
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AddCircle
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.milangtoth.rackwarden.R
import com.milangtoth.rackwarden.domain.model.ServiceInstance
import com.milangtoth.rackwarden.ui.components.ServiceIcon
import com.milangtoth.rackwarden.util.ServiceType
import kotlin.random.Random

/**
 * One widget on Home or Servarr. In edit mode it wiggles, shows a remove badge and offers screen
 * reader actions; [dragHandle] lets it be dragged. Otherwise a long press starts edit mode.
 */
@Composable
fun WidgetFrame(
    isEditing: Boolean,
    isDragging: Boolean,
    onEnterEditing: () -> Unit,
    onRemove: () -> Unit,
    onMoveEarlier: () -> Unit,
    onMoveLater: () -> Unit,
    dragHandle: Modifier,
    content: @Composable () -> Unit
) {
    val context = LocalContext.current
    val reduceMotion = remember {
        Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
    }
    val enterEditing by rememberUpdatedState(onEnterEditing)
    val moveEarlierLabel = stringResource(R.string.widget_move_earlier)
    val moveLaterLabel = stringResource(R.string.widget_move_later)
    val removeLabel = stringResource(R.string.widget_remove)

    if (!isEditing) {
        Box(
            modifier = Modifier.pointerInput(Unit) {
                // Watches before the card does, so its own tap still opens it.
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                    val released = withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) {
                        while (true) {
                            val change = awaitPointerEvent(PointerEventPass.Initial).changes.firstOrNull() ?: break
                            if (!change.pressed) break
                            if ((change.position - down.position).getDistance() > viewConfiguration.touchSlop) break
                        }
                    }
                    if (released == null) enterEditing()
                }
            }
        ) { content() }
        return
    }

    // A small random start keeps the widgets from moving in step.
    val startOffset = remember { Random.nextInt(0, 120) }
    val angle by rememberInfiniteTransition(label = "wiggle").animateFloat(
        initialValue = -1.2f,
        targetValue = 1.2f,
        animationSpec = infiniteRepeatable(
            animation = tween(140),
            repeatMode = RepeatMode.Reverse,
            initialStartOffset = StartOffset(startOffset)
        ),
        label = "wiggle angle"
    )

    Box(
        modifier = dragHandle
            .graphicsLayer { rotationZ = if (reduceMotion || isDragging) 0f else angle }
            .alpha(if (isDragging) 0.85f else 1f)
            .semantics {
                customActions = listOf(
                    CustomAccessibilityAction(moveEarlierLabel) { onMoveEarlier(); true },
                    CustomAccessibilityAction(moveLaterLabel) { onMoveLater(); true },
                    CustomAccessibilityAction(removeLabel) { onRemove(); true }
                )
            }
    ) {
        content()
        Surface(
            onClick = onRemove,
            shape = CircleShape,
            color = Color.Gray.copy(alpha = 0.9f),
            modifier = Modifier
                .align(Alignment.TopStart)
                .offset(x = (-6).dp, y = (-6).dp)
                .size(26.dp)
                .semantics { }
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = Icons.Default.Remove,
                    contentDescription = removeLabel,
                    tint = Color.White,
                    modifier = Modifier.size(16.dp)
                )
            }
        }
    }
}

/** Shown on a tab without widgets. */
@Composable
fun WidgetEmptyState(onAdd: () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 56.dp, horizontal = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Icon(
            imageVector = Icons.Default.GridView,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary.copy(alpha = 0.7f),
            modifier = Modifier.size(40.dp)
        )
        Text(
            text = stringResource(R.string.widget_empty_hint),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center
        )
        Button(onClick = onAdd) {
            Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.size(8.dp))
            Text(stringResource(R.string.widget_add))
        }
    }
}

/** Set-up services that are not on the tab yet, and every service that can be added to it. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AddWidgetSheet(
    available: List<ServiceInstance>,
    serviceTypes: List<ServiceType>,
    onAddExisting: (ServiceInstance) -> Unit,
    onAddNew: (ServiceType) -> Unit,
    onDismiss: () -> Unit
) {
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        LazyColumn(contentPadding = PaddingValues(bottom = 32.dp)) {
            item {
                Text(
                    text = stringResource(R.string.widget_add),
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp)
                )
            }
            if (available.isNotEmpty()) {
                item { SheetSection(stringResource(R.string.widget_your_services)) }
                items(available, key = { "instance-${it.id}" }) { instance ->
                    SheetRow(
                        type = instance.type,
                        title = instance.label.ifBlank { instance.type.displayName },
                        subtitle = instance.type.displayName.takeIf { it != instance.label },
                        trailing = { Icon(Icons.Default.AddCircle, contentDescription = null, tint = MaterialTheme.colorScheme.primary) },
                        onClick = { onAddExisting(instance) }
                    )
                }
            }
            item { SheetSection(stringResource(R.string.widget_add_new_service)) }
            items(serviceTypes.sortedBy { it.displayName.lowercase() }, key = { "type-${it.name}" }) { type ->
                SheetRow(
                    type = type,
                    title = type.displayName,
                    subtitle = null,
                    trailing = {
                        Icon(
                            Icons.AutoMirrored.Filled.KeyboardArrowRight,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    },
                    onClick = { onAddNew(type) }
                )
            }
        }
    }
}

@Composable
private fun SheetSection(title: String) {
    Text(
        text = title,
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.primary,
        fontWeight = FontWeight.Bold,
        modifier = Modifier.padding(start = 24.dp, end = 24.dp, top = 16.dp, bottom = 4.dp)
    )
}

@Composable
private fun SheetRow(
    type: ServiceType,
    title: String,
    subtitle: String?,
    trailing: @Composable () -> Unit,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 24.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        ServiceIcon(type = type, size = 36.dp, cornerRadius = 10.dp)
        Column(modifier = Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
            subtitle?.let {
                Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        trailing()
    }
    Spacer(Modifier.height(2.dp))
}
