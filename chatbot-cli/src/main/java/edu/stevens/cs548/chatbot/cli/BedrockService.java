package edu.stevens.cs548.chatbot.cli;

import com.anthropic.client.AnthropicClient;
import com.anthropic.client.okhttp.AnthropicOkHttpClient;
import com.anthropic.core.JsonValue;
import com.anthropic.models.messages.ContentBlockParam;
import com.anthropic.models.messages.MessageCreateParams;
import com.anthropic.models.messages.MessageParam;
import com.anthropic.models.messages.TextBlockParam;
import com.anthropic.models.messages.ToolChoice;
import com.anthropic.models.messages.ToolChoiceAny;
import com.anthropic.models.messages.ToolChoiceAuto;
import com.anthropic.models.messages.ToolResultBlockParam;
import com.anthropic.models.messages.ToolUnion;
import com.anthropic.models.messages.ToolUseBlockParam;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.modelcontextprotocol.spec.McpSchema;
import io.modelcontextprotocol.spec.McpSchema.TextContent;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import software.amazon.awssdk.core.document.Document;
import software.amazon.awssdk.core.document.Document.MapBuilder;
import software.amazon.awssdk.services.bedrockruntime.model.ContentBlock;
import software.amazon.awssdk.services.bedrockruntime.model.ConversationRole;
import software.amazon.awssdk.services.bedrockruntime.model.Message;
import software.amazon.awssdk.services.bedrockruntime.model.StopReason;
import software.amazon.awssdk.services.bedrockruntime.model.Tool;
import software.amazon.awssdk.services.bedrockruntime.model.ToolInputSchema;
import software.amazon.awssdk.services.bedrockruntime.model.ToolResultBlock;
import software.amazon.awssdk.services.bedrockruntime.model.ToolResultContentBlock;
import software.amazon.awssdk.services.bedrockruntime.model.ToolResultStatus;
import software.amazon.awssdk.services.bedrockruntime.model.ToolSpecification;
import software.amazon.awssdk.services.bedrockruntime.model.ToolUseBlock;

/**
 * Wraps the Anthropic Messages API while preserving the Bedrock SDK types
 * used by the rest of the codebase as a stable in-process surface.
 *
 * The API key must be available in the ANTHROPIC_API_KEY environment variable;
 * AnthropicOkHttpClient.fromEnv() reads it automatically.
 */
public class BedrockService {

    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final String ANTHROPIC_MODEL = "claude-haiku-4-5-20251001";
    private static final long MAX_TOKENS = 8192L;

    private final AnthropicClient anthropic;

    public BedrockService(String regionName, String modelId) {
        this.anthropic = AnthropicOkHttpClient.fromEnv();
    }

    /** Appends a user message (string shorthand) to the conversation list. */
    public void addUserMessage(List<Message> messages, String content) {
        messages.add(Message.builder()
                .role(ConversationRole.USER)
                .content(ContentBlock.fromText(content))
                .build());
    }

    /** Appends a user message from a pre-built list of ContentBlocks. */
    public void addUserMessage(List<Message> messages, List<ContentBlock> blocks) {
        messages.add(Message.builder()
                .role(ConversationRole.USER)
                .content(blocks)
                .build());
    }

    /** Appends an assistant message (string shorthand). */
    public void addAssistantMessage(List<Message> messages, String content) {
        messages.add(Message.builder()
                .role(ConversationRole.ASSISTANT)
                .content(ContentBlock.fromText(content))
                .build());
    }

    /** Appends an assistant message from a pre-built list of ContentBlocks. */
    public void addAssistantMessage(List<Message> messages, List<ContentBlock> blocks) {
        messages.add(Message.builder()
                .role(ConversationRole.ASSISTANT)
                .content(blocks)
                .build());
    }

    /**
     * Calls the Anthropic Messages API and returns a {@link ChatResponse}
     * shaped with Bedrock SDK types so the rest of the code is unchanged.
     */
    public ChatResponse chat(List<Message> messages, List<Tool> tools) {
        return chat(messages, tools, null);
    }

    public ChatResponse chat(List<Message> messages, List<Tool> tools, String toolChoice) {

        List<MessageParam> anthropicMessages = new ArrayList<>(messages.size());
        for (Message m : messages) {
            anthropicMessages.add(toAnthropicMessage(m));
        }

        MessageCreateParams.Builder paramsBuilder = MessageCreateParams.builder()
                .model(ANTHROPIC_MODEL)
                .maxTokens(MAX_TOKENS)
                .messages(anthropicMessages);

        if (tools != null && !tools.isEmpty()) {
            List<ToolUnion> anthropicTools = new ArrayList<>(tools.size());
            for (Tool t : tools) {
                anthropicTools.add(toAnthropicTool(t));
            }
            paramsBuilder.tools(anthropicTools);

            if ("any".equalsIgnoreCase(toolChoice)) {
                paramsBuilder.toolChoice(ToolChoice.ofAny(ToolChoiceAny.builder().build()));
            } else if ("auto".equalsIgnoreCase(toolChoice)) {
                paramsBuilder.toolChoice(ToolChoice.ofAuto(ToolChoiceAuto.builder().build()));
            }
        }

        com.anthropic.models.messages.Message response =
                anthropic.messages().create(paramsBuilder.build());

        List<ContentBlock> parts = fromAnthropicContent(response.content());
        StopReason stopReason = fromAnthropicStopReason(response.stopReason());

        StringBuilder text = new StringBuilder();
        for (ContentBlock block : parts) {
            if (block.text() != null) {
                if (!text.isEmpty()) {
                    text.append("\n");
                }
                text.append(block.text());
            }
        }

        return new ChatResponse(parts, stopReason, text.toString());
    }

    // -----------------------------------------------------------------------
    // Bedrock -> Anthropic conversion
    // -----------------------------------------------------------------------

    private static MessageParam toAnthropicMessage(Message message) {
        List<ContentBlockParam> blocks = new ArrayList<>();

        for (ContentBlock cb : message.content()) {
            if (cb.text() != null) {
                blocks.add(ContentBlockParam.ofText(
                        TextBlockParam.builder().text(cb.text()).build()));
            } else if (cb.toolUse() != null) {
                ToolUseBlock tu = cb.toolUse();
                blocks.add(ContentBlockParam.ofToolUse(
                        ToolUseBlockParam.builder()
                                .id(tu.toolUseId())
                                .name(tu.name())
                                .input(JsonValue.from(documentToObject(tu.input())))
                                .build()));
            } else if (cb.toolResult() != null) {
                ToolResultBlock tr = cb.toolResult();
                StringBuilder text = new StringBuilder();
                for (ToolResultContentBlock c : tr.content()) {
                    if (c.text() != null) {
                        if (!text.isEmpty()) {
                            text.append("\n");
                        }
                        text.append(c.text());
                    }
                }
                blocks.add(ContentBlockParam.ofToolResult(
                        ToolResultBlockParam.builder()
                                .toolUseId(tr.toolUseId())
                                .content(text.toString())
                                .isError(ToolResultStatus.ERROR.equals(tr.status()))
                                .build()));
            }
        }

        MessageParam.Role role = ConversationRole.ASSISTANT.equals(message.role())
                ? MessageParam.Role.ASSISTANT
                : MessageParam.Role.USER;

        return MessageParam.builder()
                .role(role)
                .contentOfBlockParams(blocks)
                .build();
    }

    private static ToolUnion toAnthropicTool(Tool t) {
        ToolSpecification spec = t.toolSpec();
        Object schemaObj = documentToObject(spec.inputSchema().json());

        Object propertiesObj = new LinkedHashMap<>();
        if (schemaObj instanceof Map<?, ?> schemaMap) {
            Object props = schemaMap.get("properties");
            if (props != null) {
                propertiesObj = props;
            }
        }

        com.anthropic.models.messages.Tool.InputSchema inputSchema =
                com.anthropic.models.messages.Tool.InputSchema.builder()
                        .properties(JsonValue.from(propertiesObj))
                        .build();

        com.anthropic.models.messages.Tool tool =
                com.anthropic.models.messages.Tool.builder()
                        .name(spec.name())
                        .description(spec.description())
                        .inputSchema(inputSchema)
                        .build();

        return ToolUnion.ofTool(tool);
    }

    // -----------------------------------------------------------------------
    // Anthropic -> Bedrock conversion
    // -----------------------------------------------------------------------

    private static List<ContentBlock> fromAnthropicContent(
            List<com.anthropic.models.messages.ContentBlock> blocks) {
        List<ContentBlock> out = new ArrayList<>(blocks.size());
        for (com.anthropic.models.messages.ContentBlock block : blocks) {
            if (block.text().isPresent()) {
                out.add(ContentBlock.fromText(block.text().get().text()));
            } else if (block.toolUse().isPresent()) {
                com.anthropic.models.messages.ToolUseBlock tu = block.toolUse().get();
                Object input = tu._input().convert(Object.class);
                out.add(ContentBlock.fromToolUse(
                        ToolUseBlock.builder()
                                .toolUseId(tu.id())
                                .name(tu.name())
                                .input(objectToDocument(input))
                                .build()));
            }
            // thinking / redacted-thinking blocks are skipped (not used downstream)
        }
        return out;
    }

    private static StopReason fromAnthropicStopReason(
            Optional<com.anthropic.models.messages.Message.StopReason> sr) {
        if (sr.isEmpty()) {
            return StopReason.END_TURN;
        }
        String name = sr.get().asString();
        return switch (name) {
            case "tool_use" -> StopReason.TOOL_USE;
            case "max_tokens" -> StopReason.MAX_TOKENS;
            case "stop_sequence" -> StopReason.STOP_SEQUENCE;
            default -> StopReason.END_TURN;
        };
    }

    // -----------------------------------------------------------------------
    // Document <-> plain-Java converters
    // -----------------------------------------------------------------------

    /** Convert a Bedrock Document to a plain Java Map/List/scalar tree. */
    private static Object documentToObject(Document doc) {
        if (doc == null) return null;
        try {
            String json = MAPPER.writeValueAsString(doc.unwrap());
            return MAPPER.readValue(json, new TypeReference<Object>() {});
        } catch (Exception e) {
            return new LinkedHashMap<>();
        }
    }

    /** Convert a plain Java Map/List/scalar tree to a Bedrock Document. */
    private static Document objectToDocument(Object obj) {
        if (obj == null) return Document.fromNull();
        if (obj instanceof String s) return Document.fromString(s);
        if (obj instanceof Boolean b) return Document.fromBoolean(b);
        if (obj instanceof Integer i) return Document.fromNumber(i);
        if (obj instanceof Long l) return Document.fromNumber(l);
        if (obj instanceof Double d) return Document.fromNumber(d);
        if (obj instanceof Float f) return Document.fromNumber(f);
        if (obj instanceof java.math.BigDecimal bd) return Document.fromNumber(bd);
        if (obj instanceof java.math.BigInteger bi) return Document.fromNumber(bi);
        if (obj instanceof Number n) return Document.fromNumber(n.doubleValue());
        if (obj instanceof List<?> list) {
            List<Document> docs = new ArrayList<>(list.size());
            for (Object x : list) docs.add(objectToDocument(x));
            return Document.fromList(docs);
        }
        if (obj instanceof Map<?, ?> map) {
            MapBuilder mb = Document.mapBuilder();
            for (Map.Entry<?, ?> e : map.entrySet()) {
                mb.putDocument(String.valueOf(e.getKey()), objectToDocument(e.getValue()));
            }
            return mb.build();
        }
        throw new IllegalArgumentException("Unsupported value: " + obj.getClass());
    }

    // -----------------------------------------------------------------------
    // MCP -> Bedrock helpers (still used by CliChat / Chat for tool listing)
    // -----------------------------------------------------------------------

    private static ContentBlock toContentBlock(McpSchema.Content content) {
        switch (content) {
            case TextContent tx -> { return ContentBlock.fromText(tx.text()); }
            default -> throw new IllegalArgumentException("Invalid content type: " + content.type());
        }
    }

    public static List<Message> toBedrockMessages(List<McpSchema.PromptMessage> promptMessages) {
        List<Message> out = new ArrayList<>();
        for (McpSchema.PromptMessage pm : promptMessages) {
            ConversationRole role = "assistant".equals(pm.role().name())
                    ? ConversationRole.ASSISTANT
                    : ConversationRole.USER;
            out.add(Message.builder()
                    .role(role)
                    .content(toContentBlock(pm.content()))
                    .build());
        }
        return out;
    }

    private static Document toBedrockDocument(Object schema) {
        switch (schema) {
            case String s -> { return Document.fromString(s); }
            case List<?> xs -> {
                List<Document> docs = new ArrayList<>();
                for (Object x : xs) {
                    docs.add(toBedrockDocument(x));
                }
                return Document.fromList(docs);
            }
            case Map<?, ?> map -> {
                MapBuilder mb = Document.mapBuilder();
                for (Map.Entry<?, ?> m : map.entrySet()) {
                    mb.putDocument((String) m.getKey(), toBedrockDocument(m.getValue()));
                }
                return mb.build();
            }
            default -> throw new IllegalArgumentException("Invalid schema: " + schema);
        }
    }

    public static List<Tool> toBedrockTools(List<McpSchema.Tool> mcpTools) {
        List<Tool> out = new ArrayList<>();
        for (McpSchema.Tool t : mcpTools) {

            Document schemaDocument = Document.mapBuilder()
                    .putString("type", "object")
                    .putDocument("properties", toBedrockDocument(t.inputSchema().properties()))
                    .putDocument("required", toBedrockDocument(t.inputSchema().required()))
                    .putBoolean("additionalProperties", false)
                    .build();

            ToolInputSchema inputSchema = ToolInputSchema.builder()
                    .json(schemaDocument)
                    .build();

            out.add(Tool.builder()
                    .toolSpec(ToolSpecification.builder()
                            .name(t.name())
                            .description(t.description())
                            .inputSchema(inputSchema)
                            .build())
                    .build());
        }
        return out;
    }


    public record ChatResponse(
            List<ContentBlock> parts,
            StopReason stopReason,
            String text) {}
}