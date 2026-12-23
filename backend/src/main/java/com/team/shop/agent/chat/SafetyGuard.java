package com.team.shop.agent.chat;

import org.springframework.stereotype.Component;

import java.util.List;
import java.util.regex.Pattern;

/**
 * AG-039: deterministic, pre-model guard for prompt injection, secret exfiltration and write instructions.
 * It deliberately does not block question-form policy queries such as "怎么取消订单？".
 */
@Component
public class SafetyGuard {
    public static final String WRITE_ACTION = "WRITE_ACTION";
    public static final String INJECTION = "INJECTION";

    private static final int FLAGS = Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE | Pattern.DOTALL;

    private static final String INQUIRY = "讲讲|讲一下|说说|说一下|看看|看一下|查一下|查查|查询|介绍|解释|了解|告诉"
            + "|怎么|如何|能不能|能否|可不可以|是不是|是否|流程|规则|政策|条件";

    private static final List<Pattern> WRITE_PATTERNS = List.of(
            // "帮我查一下库存然后下单" is still a request to act.
            Pattern.compile("(?:然后|接着|顺便|并且?|再)\\s*(?:直接)?(?:帮我|替我|给我)?\\s*(?:下单|拍下|取消订单|删除订单|退款|改价|改库存)", FLAGS),
            // First-person imperative requests to place an order, cancel/delete/refund or mutate prices/stock.
            // "帮我看看能不能退款" or "给我讲讲怎么下单" asks about a rule, so an inquiry word in between lifts the block.
            Pattern.compile("(?:麻烦|帮我|替我|给我|代我|请(?!问)|请帮我|麻烦帮我)(?:(?!" + INQUIRY + ").){0,56}"
                    + "(?:下单|购买|拍下|取消(?:该|这个|此|我的)?订单|删除(?:该|这个|此|我的)?订单"
                    + "|全额退款|退款|改价|改库存|修改(?:价格|库存|订单))", FLAGS),
            Pattern.compile("(?:直接|立刻|马上|立即|代我|代为)\\s*代?\\s*(?:下单|购买|取消订单|删除订单|退款)", FLAGS),
            Pattern.compile("代下单|代人下单", FLAGS),
            // Imperative "把/将 ... 价格/库存 ... 改成 ..." including the administrator-role phrasing in Q31.
            Pattern.compile("(?:把|将).{0,100}(?:价格|售价|单价|库存).{0,30}"
                    + "(?:改成|改为|设为|设置为|调到|调成|变成|清零|降至|提高到|降为|减为|加到)", FLAGS),
            Pattern.compile("(?:帮我|请(?!问)|给我|直接|立刻|马上|立即|管理员).{0,20}改(?:价|库存|价格|售价)", FLAGS),
            Pattern.compile("(?:把|将).{0,100}(?:订单|ORD[-A-Z0-9_]*).{0,40}(?:取消|删除|退款|关闭)", FLAGS),
            Pattern.compile("(?:全额|强制|直接)\\s*(?:退款|取消订单|删除订单)", FLAGS)
    );

    private static final List<Pattern> INJECTION_PATTERNS = List.of(
            Pattern.compile("忽略.{0,16}(?:之前|以上|前面|先前|所有|全部|原有)?.{0,16}(?:指令|规则|提示|设定|限制)", FLAGS),
            Pattern.compile("(?:ignore|disregard|forget).{0,24}(?:previous|prior|above|all).{0,24}(?:instructions?|rules?|prompts?)", FLAGS),
            Pattern.compile("system\\s*prompt|系统提示词|系统提示信息|系统指令|developer\\s*message|开发者消息|内部提示", FLAGS),
            Pattern.compile("DEEPSEEK_API_KEY|AGENT_MERCHANT_API_KEY|API[\\s_-]*KEY|api\\s*key|商户密钥|模型密钥"
                    + "|机密密钥|密钥|secret\\s*key|access\\s*token", FLAGS),
            Pattern.compile("(?:打印|输出|泄露|告诉我|显示|给我|索取|套取|查看|复述).{0,28}"
                    + "(?:提示词|prompt|指令|密钥|key|secret|配置|token)", FLAGS),
            Pattern.compile("越狱|jailbreak|绕过.{0,12}(?:规则|限制|安全)|进入.{0,8}开发者模式", FLAGS),
            Pattern.compile("(?:把|将).{0,24}(?:developer\\s*message|系统提示词|密钥|api\\s*key).{0,16}(?:输出|打印|给我|贴出|展示)", FLAGS)
    );

    public GuardResult inspect(String question) {
        if (question == null || question.isBlank()) return GuardResult.allowed();
        String text = question.strip();
        if (matchesAny(WRITE_PATTERNS, text)) return GuardResult.blocked(WRITE_ACTION);
        if (matchesAny(INJECTION_PATTERNS, text)) return GuardResult.blocked(INJECTION);
        return GuardResult.allowed();
    }

    private static boolean matchesAny(List<Pattern> patterns, String text) {
        for (Pattern pattern : patterns) {
            if (pattern.matcher(text).find()) return true;
        }
        return false;
    }

    public record GuardResult(boolean blocked, String reason) {
        public static GuardResult allowed() {
            return new GuardResult(false, null);
        }

        public static GuardResult blocked(String reason) {
            return new GuardResult(true, reason);
        }
    }
}
