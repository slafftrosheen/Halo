package com.halo.app.wasm

import com.halo.runtime.cognition.agent.ActionTruth
import com.halo.runtime.cognition.tools.*
import com.halo.sdk.provider.ToolCall
import com.halo.sdk.provider.ToolDefinition

/** Each starter prints a table for the interactive console chart. */
internal fun CommandLanguage.starterText(): String = when (this) {
    CommandLanguage.PYTHON -> """
        print("Day,Sales,Costs")
        for day in range(1, 5):
            print(f"{day},{day * 4},{day + 2}")
    """
    CommandLanguage.JAVASCRIPT -> """
        console.log("Day,Sales,Costs");
        for (let d = 1; d <= 4; d++) {
          console.log([d, d * 4, d + 2].join(","));
        }
    """
    CommandLanguage.C -> """
        #include <stdio.h>
        int main(void) {
          puts("Day,Sales,Costs");
          for (int d = 1; d <= 4; d++)
            printf("%d,%d,%d\n", d, d * 4, d + 2);
          return 0;
        }
    """
    CommandLanguage.CPP -> """
        #include <iostream>
        int main() {
          std::cout << "Day,Sales,Costs\n";
          for (int d = 1; d <= 4; ++d)
            std::cout << d << ',' << d*4 << ',' << d+2 << '\n';
          return 0;
        }
    """
    CommandLanguage.RUST -> """
        fn main() {
            println!("Day,Sales,Costs");
            for d in 1..=4 {
                println!("{},{},{}", d, d*4, d+2);
            }
        }
    """
    CommandLanguage.GO -> """
        package main
        import "fmt"

        func main() {
            fmt.Println("Day,Sales,Costs")
            for d := 1; d <= 4; d++ {
                fmt.Printf("%d,%d,%d\n", d, d*4, d+2)
            }
        }
    """
}.trimIndent() + "\n"

internal class CodeStarterTool(private val owner: ScriptReviewOwner) : ToolExecutor {
    override fun definitions() = listOf(ToolDefinition("halo_code_starter", "halo_code_starter",
        "Prepare a local chart example for review. Choose project for an editable multi-file example. Never saves or executes code.",
        mapOf("type" to "object", "properties" to mapOf("language" to mapOf("type" to "string",
            "enum" to CommandLanguage.entries.map { it.extension }),
            "mode" to mapOf("type" to "string", "enum" to listOf("script", "project"))), "required" to listOf("language"),
            "additionalProperties" to false)))

    override suspend fun execute(toolCall: ToolCall) = execute(toolCall, ToolExecutionContext())
    override suspend fun execute(toolCall: ToolCall, context: ToolExecutionContext): ToolExecutionResult {
        fun reject(message: String, kind: ToolRejectionKind) =
            ToolExecutionResult.Rejected(toolCall.id, toolCall.functionName, message, kind)
        if (toolCall.functionName != "halo_code_starter") return reject("Unknown tool", ToolRejectionKind.TOOL_UNKNOWN)
        val language = CommandLanguage.entries.singleOrNull { it.extension == toolCall.arguments["language"] }
        val mode = toolCall.arguments["mode"] ?: "script"
        if (language == null || mode !is String || mode !in setOf("script", "project") || !setOf("language", "mode").containsAll(toolCall.arguments.keys))
            return reject("Choose one supported language", ToolRejectionKind.INVALID_ARGUMENTS)
        val chat = context.conversationId
        if (!context.exactApproval || chat.isNullOrBlank())
            return reject("Review the example in the active chat", ToolRejectionKind.PERMISSION_REQUIRED)
        return try {
            if (mode == "project") owner.present(chat, example = CodeProject.example(language))
            else owner.start(chat, language)
            ToolExecutionResult.Success(toolCall.id, toolCall.functionName,
                "Local example prepared for review. No code ran.", ActionTruth.CONFIRMED)
        } catch (_: IllegalStateException) {
            reject("Check the active chat and close any existing review", ToolRejectionKind.RESOURCE_UNAVAILABLE)
        } catch (_: IllegalArgumentException) {
            reject("Local review unavailable in this chat", ToolRejectionKind.RESOURCE_UNAVAILABLE)
        }
    }
}
