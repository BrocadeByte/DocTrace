package com.doctrace.rag.assistant.agent;

import com.doctrace.rag.common.exception.BusinessException;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;

import java.util.List;

/** HITL 批准后才执行。回答来自本次恢复请求，不接受模型生成的回答。 */
public final class AskUserTool {
    public static final String NAME = "askUser";
    private final String answer;

    public AskUserTool(String answer) {
        this.answer = answer;
    }

    @Tool(name = NAME, description = "仅在无法确定用户意图且会影响回答或检索时，单独调用此工具询问用户，等待真实回答。")
    public String askUser(
            @ToolParam(description = "一个简明的澄清问题，最多500字") String question,
            @ToolParam(required = false, description = "需要确认的原因") String description,
            @ToolParam(required = false, description = "至多6个互斥或可组合的选项，无候选时传空数组。界面已提供保留原问题和自定义输入。") List<String> options,
            @ToolParam(required = false, description = "是否允许多选") Boolean allowMultiple
    ) {
        if (answer == null) {
            throw new BusinessException("尚未收到用户回复");
        }
        return answer;
    }
}
