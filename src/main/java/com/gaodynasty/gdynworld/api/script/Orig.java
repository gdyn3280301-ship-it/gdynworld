package com.gaodynasty.gdynworld.api.script;

/** {@code @Around} 里调下一层（更内层的钩子，最后是原来的实现）。 */
public interface Orig<R> {
    /** 用原来的参数调。 */
    R call();

    /** 换参数调（个数、类型要和目标一样）。 */
    R call(Object... args);

    /** 当前的参数。 */
    Args args();
}
