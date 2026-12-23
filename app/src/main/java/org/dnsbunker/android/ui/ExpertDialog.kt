package org.dnsbunker.android.ui

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import org.dnsbunker.android.R

@Composable
internal fun ExpertDialog(title: Int, body: Int, confirm: Int, seconds: Int, onConfirm: () -> Unit, onDismiss: () -> Unit, vararg values: Any) {
    val danger = MaterialTheme.colorScheme.error
    var left by rememberSaveable { mutableIntStateOf(seconds) }
    LaunchedEffect(Unit) {
        while (left > 0) {
            delay(1_000)
            left--
        }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(title)) },
        text = { DialogBody { Text(highlighted(stringResource(body), danger, *values), fontSize = 14.sp, lineHeight = 20.sp) } },
        confirmButton = {
            TextButton(onClick = onConfirm, enabled = left == 0, colors = ButtonDefaults.textButtonColors(contentColor = danger)) {
                Text(stringResource(confirm) + if (left > 0) " ($left)" else "")
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

internal fun highlighted(text: String, color: Color, vararg values: Any): AnnotatedString = buildAnnotatedString {
    text.split('*').forEachIndexed { index, part ->
        val shown = part.format(*values)
        if (index % 2 == 0) append(shown) else withStyle(SpanStyle(color, fontWeight = FontWeight.SemiBold)) { append(shown) }
    }
}
