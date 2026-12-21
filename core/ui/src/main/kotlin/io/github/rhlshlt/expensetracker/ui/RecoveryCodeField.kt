package io.github.rhlshlt.expensetracker.ui

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation
import io.github.rhlshlt.expensetracker.domain.RecoveryCode

/**
 * For typing a whole recovery code. Shows it in the same groups as the written one, however it is
 * typed, and counts the characters, so a missing or extra one is easy to find.
 */
@Composable
fun RecoveryCodeField(label: String, value: String, onChange: (String) -> Unit, modifier: Modifier = Modifier) {
    OutlinedTextField(
        value = value,
        onValueChange = { onChange(RecoveryCode.clean(it)) },
        modifier = modifier.fillMaxWidth(),
        textStyle = LocalTextStyle.current.copy(fontFamily = FontFamily.Monospace),
        label = { Text(label) },
        supportingText = { Text(stringResource(R.string.recovery_code_count, value.length, RecoveryCode.LENGTH)) },
        isError = value.length > RecoveryCode.LENGTH,
        visualTransformation = CodeGroups,
        // Password type keeps the keyboard from learning the code.
        keyboardOptions = KeyboardOptions(
            capitalization = KeyboardCapitalization.Characters,
            autoCorrectEnabled = false,
            keyboardType = KeyboardType.Password,
            imeAction = ImeAction.Done,
        ),
        // The whole code stays visible, over two lines if needed.
        maxLines = 3,
    )
}

/** Shows a space between the groups without adding it to the text. */
internal object CodeGroups : VisualTransformation {
    override fun filter(text: AnnotatedString): TransformedText {
        val length = text.length
        return TransformedText(
            AnnotatedString(text.text.chunked(RecoveryCode.GROUP).joinToString(" ")),
            object : OffsetMapping {
                override fun originalToTransformed(offset: Int) = offset + spacesBefore(offset)

                override fun transformedToOriginal(offset: Int) =
                    (offset - offset / (RecoveryCode.GROUP + 1)).coerceIn(0, length)
            },
        )
    }

    private fun spacesBefore(offset: Int) = if (offset == 0) 0 else (offset - 1) / RecoveryCode.GROUP
}
