package com.dino.message.corefeature.presentation.resource

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import com.dino.message.corefeature.domain.model.AppStringKey
import com.dino.message.corefeature.domain.resource.StringResolver
import org.jetbrains.compose.resources.stringResource

private val argumentPattern = Regex("""%(\d+)\$[sd]""")

@Composable
internal fun rememberMobileStringResolver(): StringResolver {
    val templates = buildMap {
        for (key in AppStringKey.entries) {
            put(key, stringResource(key.toComposeStringResource()))
        }
    }
    val currentTemplates = rememberUpdatedState(templates)
    return remember {
        object : StringResolver {
            override fun resolve(key: AppStringKey, vararg args: Any): String {
                val template = currentTemplates.value.getValue(key)
                return argumentPattern.replace(template) { match ->
                    val index = match.groupValues[1].toInt() - 1
                    args.getOrNull(index)?.toString() ?: match.value
                }
            }
        }
    }
}
