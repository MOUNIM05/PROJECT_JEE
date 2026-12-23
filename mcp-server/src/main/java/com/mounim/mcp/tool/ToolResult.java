package com.mounim.mcp.tool;
import com.fasterxml.jackson.databind.JsonNode;
public record ToolResult(String status, JsonNode data, String message, boolean simulated) { }
