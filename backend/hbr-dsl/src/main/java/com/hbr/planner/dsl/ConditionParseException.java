package com.hbr.planner.dsl;

/**
 * 条件 DSL 的词法 / 语法错误。
 *
 * <p>携带精确的 0 基字符偏移、1 基行号与 1 基列号，便于定位问题表达式。
 */
public class ConditionParseException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    /** 0 基字符偏移。 */
    private final int position;

    /** 1 基行号。 */
    private final int line;

    /** 1 基列号。 */
    private final int column;

    /**
     * 构造带位置信息的解析异常。
     *
     * @param message  诊断消息
     * @param position 0 基字符偏移
     * @param line     1 基行号
     * @param column   1 基列号
     */
    public ConditionParseException(String message, int position, int line, int column) {
        super(formatMessage(message, position, line, column));
        this.position = position;
        this.line = line;
        this.column = column;
    }

    /**
     * 构造带位置信息与根因的解析异常。
     *
     * @param message  诊断消息
     * @param position 0 基字符偏移
     * @param line     1 基行号
     * @param column   1 基列号
     * @param cause    根因
     */
    public ConditionParseException(String message, int position, int line, int column, Throwable cause) {
        super(formatMessage(message, position, line, column), cause);
        this.position = position;
        this.line = line;
        this.column = column;
    }

    public int position() {
        return position;
    }

    public int line() {
        return line;
    }

    public int column() {
        return column;
    }

    /**
     * 把诊断消息与位置信息拼装为完整消息。
     */
    private static String formatMessage(String message, int position, int line, int column) {
        return message + " (position=" + position + ", line=" + line + ", column=" + column + ")";
    }
}
