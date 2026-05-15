package edu.stevens.cs548.chatbot.cli;

import java.util.ArrayList;
import java.util.List;
import software.amazon.awssdk.services.bedrockruntime.model.ContentBlock;
import software.amazon.awssdk.services.bedrockruntime.model.Message;
import software.amazon.awssdk.services.bedrockruntime.model.StopReason;

/**
 * Maintains the running conversation and drives the tool-use loop:
 * call Bedrock → if tool_use, dispatch tools and continue → else return.
 */
public class Chat {

    protected final BedrockService bedrockService;
    protected final Client client;
    protected final List<Message> messages = new ArrayList<>();
    protected boolean forceToolUse = false;

    public Chat(BedrockService bedrockService, Client client) {
        this.bedrockService = bedrockService;
        this.client = client;
    }

    // -----------------------------------------------------------------------
    // _process_query — override in subclasses to customise message building
    // -----------------------------------------------------------------------

    /**
     * Appends the user turn to {@code messages}. Subclasses can override to
     * inject extra context (e.g. document resources, commands).
     */
    protected void processQuery(String query) {
        bedrockService.addUserMessage(messages, query);
    }

    /**
     * Runs one complete user turn, including any tool-use rounds, and returns
     * the final text response from the model.
     */
    public String run(String query) throws Exception {
        // Bug 2 fix: each top-level user turn starts with a clean slate so
        // orphaned tool_use blocks from prior turns can't leak into the next
        // request (Anthropic rejects tool_use without paired tool_result).
        messages.clear();

        processQuery(query);

        String finalTextResponse = "";
        boolean firstIteration = true;

        while (true) {

            BedrockService.ChatResponse response = null;
            List<software.amazon.awssdk.services.bedrockruntime.model.Tool> tools = BedrockService.toBedrockTools(client.listTools());
            String toolChoice = (firstIteration && forceToolUse) ? "any" : null;
            firstIteration = false;
            response = bedrockService.chat(messages, tools, toolChoice);

            bedrockService.addAssistantMessage(messages, response.parts());

            if (StopReason.TOOL_USE.equals(response.stopReason())) {
                client.getLogger().info("The model has requested the use of some tools.");

                // Print any partial text the model emitted alongside tool calls
                if (!response.text().isBlank()) {
                    App.msgln(response.text());
                }

                List<ContentBlock> toolResults = ToolManager.executeToolRequests(client, response.parts());
                bedrockService.addUserMessage(messages, toolResults);

            } else {
                finalTextResponse = response.text();
                client.getLogger().info("Final response stopReason=" + response.stopReason()
                        + " textLength=" + finalTextResponse.length());
                if (finalTextResponse.isBlank()) {
                    client.getLogger().info("Final response had no text blocks; stopReason="
                            + response.stopReason() + ", parts=" + response.parts().size());
                }
                break;
            }
        }

        forceToolUse = false;
        return finalTextResponse;
    }
}
