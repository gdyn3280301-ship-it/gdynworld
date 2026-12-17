package com.gaodynasty.gdynworld.api.script;

/** 一次订阅（{@link Signal#on}）。关掉以后不再收到；关两次没事。 */
public interface Subscription extends AutoCloseable {
    @Override
    void close();
}
