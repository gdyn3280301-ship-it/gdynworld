package com.gaodynasty.gdynworld.internal.exec;

import com.gaodynasty.gdynworld.api.script.Command;
import org.jetbrains.annotations.Nullable;

/**
 * 一次结构修改（插入、追加、替换、移除、重排……）。统一经过 {@link Arbiter}：内置规则和规则脚本可以接受、调整（换操作、改优先级）
 * 或拒绝，通过以后执行器在安全点提交。
 * <ul>
 *   <li>{@link Op#REPLACE}：去掉命令区里身体部位和它冲突的分支，放进来；</li>
 *   <li>{@link Op#APPEND}：排到队尾（冲突的不结束分支——待命、巡逻——被顶掉）；</li>
 *   <li>{@link Op#FRONT}：插到还没开始的那些前面；</li>
 *   <li>{@link Op#RUN}：自主的事，要比冲突的分支都急才接受（{@code Autonomy.beats}），比它不急的自主分支被顶掉；
 *       十万火急的能顶到玩家命令前面（命令暂停，做完接着做）；</li>
 *   <li>{@link Op#RESIDENT}：装进常驻区（同一个 key 的替换掉旧的）；</li>
 *   <li>{@link Op#REMOVE} / {@link Op#REORDER} / {@link Op#STOP}：撤掉一个、挪位置、撤掉整个命令区；</li>
 *   <li>{@link Op#SWAP}：运行中把分支里稳定 ID 是 {@link #nodeId()} 的节点换掉（深层改树）。</li>
 * </ul>
 */
public final class Edit {
    public enum Op { REPLACE, APPEND, FRONT, RUN, RESIDENT, REMOVE, REORDER, STOP, SWAP }

    private final Object actor;
    private Op op;
    @Nullable
    private final Branch<?> branch;
    private Command command;
    private int index;
    private boolean rejected;
    @Nullable
    private String reason;
    @Nullable
    private String nodeId;

    Edit(Object actor, Op op, @Nullable Branch<?> branch, Command command, int index) {
        this.actor = actor;
        this.op = op;
        this.branch = branch;
        this.command = command;
        this.index = index;
    }

    /** 改的是谁的执行器（{@code GdynNpc}、{@code BuildingInstance}、上层调度者）。 */
    public Object actor() {
        return actor;
    }

    public Op op() {
        return op;
    }

    /** 放进来的（或者被撤掉、挪动的）分支。STOP 没有。 */
    @Nullable
    public Branch<?> branch() {
        return branch;
    }

    /** 这次修改的来源和参数（玩家、修饰、入队方式、经谁转交）。 */
    public Command command() {
        return command;
    }

    /** REORDER 的目标位置。 */
    public int index() {
        return index;
    }

    /** 换一种操作（比如 Shift 追加时改成插队首）。 */
    public void op(Op op) {
        this.op = op;
    }

    public void index(int i) {
        this.index = i;
    }

    /** 改优先级（{@code Autonomy} 的尺子）。 */
    public void priority(int p) {
        if (branch != null) {
            branch.priority = p;
        }
    }

    /** 拒绝（原因是语言键，告诉下令的人）。 */
    public void reject(String reason) {
        this.rejected = true;
        this.reason = reason;
    }

    /** SWAP 换的是哪个节点（稳定节点 ID）。 */
    @Nullable
    public String nodeId() {
        return nodeId;
    }

    Edit nodeId(String id) {
        this.nodeId = id;
        return this;
    }

    public boolean rejected() {
        return rejected;
    }

    @Nullable
    public String reason() {
        return reason;
    }

    void command(Command c) {
        this.command = c;
    }
}
