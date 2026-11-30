package dev.astra.items.skill;

/**
 * 解析后的 MythicMobs 技能行。
 *
 * @param raw          原始行
 * @param skillName    技能名（skill{s=名字} 里的名字）
 * @param trigger      触发条件（已转小写，如 onleftclick / ontimer）
 * @param timerSeconds ~onTimer:N 的秒数，0 表示非定时
 * @param error        解析错误，null 表示有效
 */
public record SkillLine(String raw, String skillName, String trigger, int timerSeconds, String error) {

    public boolean valid() {
        return error == null;
    }

    public boolean timer() {
        return timerSeconds > 0 && "ontimer".equals(trigger);
    }
}
