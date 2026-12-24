package com.hbr.planner.model.ir;

/**
 * 多语言文本。
 *
 * <p>字符串字段在紧凑构造器中把 {@code null} 规范化为空串。
 */
public record LocalizedText(String ja, String zhCn, String zhTw) {

    public LocalizedText {
        ja = IrCollections.emptyIfNull(ja);
        zhCn = IrCollections.emptyIfNull(zhCn);
        zhTw = IrCollections.emptyIfNull(zhTw);
    }

    /**
     * 按 {@code zhCn -> zhTw -> ja} 的顺序返回首个非空白字符串。
     *
     * @return 首个非空白文本；全部为空白时返回空串
     */
    public String displayZh() {
        if (!zhCn.isBlank()) {
            return zhCn;
        }
        if (!zhTw.isBlank()) {
            return zhTw;
        }
        if (!ja.isBlank()) {
            return ja;
        }
        return "";
    }
}
