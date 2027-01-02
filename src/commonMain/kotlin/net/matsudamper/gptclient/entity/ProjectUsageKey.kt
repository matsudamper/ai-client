package net.matsudamper.gptclient.entity

import net.matsudamper.gptclient.room.entity.BuiltinProjectId
import net.matsudamper.gptclient.room.entity.ProjectId

fun projectUsageKey(builtinProjectId: BuiltinProjectId): String = "builtin:${builtinProjectId.id}"

/** プロジェクトを使わない通常のチャット */
const val NORMAL_CHAT_KEY: String = "normal"

fun projectUsageKey(projectId: ProjectId): String = "project:${projectId.id}"
