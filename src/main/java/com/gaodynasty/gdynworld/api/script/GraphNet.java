package com.gaodynasty.gdynworld.api.script;

import java.util.*;

/** Owner-thread undirected graph. Stable immutable keys, no world lookups, no polling.
 * Component views are live until the next mutation. Edge payloads belong to the script. */
public final class GraphNet<K> implements AutoCloseable {
    private final Map<K,Node<K>> nodes=new HashMap<>();
    private long revision;

    private static final class Node<K> {
        final K key;
        final Set<K> links=new LinkedHashSet<>();
        Group<K> group;
        Node(K key) { this.key=key; }
    }
    private static final class Group<K> {
        final Set<K> members=new LinkedHashSet<>();
        long version;
    }

    public long version() { return revision; }
    public long version(K key) { var n=nodes.get(key); return n==null ? 0 : n.group.version; }
    public int size() { return nodes.size(); }
    public Set<K> component(K key) {
        var n=nodes.get(key);
        return n==null ? Set.of() : Collections.unmodifiableSet(n.group.members);
    }
    public Set<K> neighbors(K key) {
        var n=nodes.get(key);
        return n==null ? Set.of() : Collections.unmodifiableSet(n.links);
    }
    public boolean connected(K a,K b) {
        var n=nodes.get(a); var m=nodes.get(b);
        return n!=null && m!=null && n.group==m.group;
    }
    public boolean add(K key) {
        if (nodes.containsKey(Objects.requireNonNull(key))) return false;
        var node=new Node<>(key);
        node.group=new Group<>();
        node.group.members.add(key);
        node.group.version=++revision;
        nodes.put(key,node);
        return true;
    }
    public boolean connect(K a,K b) {
        Objects.requireNonNull(a); Objects.requireNonNull(b);
        if (a.equals(b)) return false;
        add(a); add(b);
        var n=nodes.get(a); var m=nodes.get(b);
        if (!n.links.add(b)) return false;
        m.links.add(a);
        var big=n.group; var small=m.group;
        if (big.members.size()<small.members.size()) { var tmp=big; big=small; small=tmp; }
        if (big!=small) for (K key:small.members) {
            big.members.add(key);
            nodes.get(key).group=big;
        }
        big.version=++revision;
        return true;
    }
    public boolean disconnect(K a,K b) {
        var n=nodes.get(a);
        if (n==null || !n.links.remove(b)) return false;
        nodes.get(b).links.remove(a);
        split(n.group);
        return true;
    }
    public boolean remove(K key) {
        var n=nodes.remove(key);
        if (n==null) return false;
        for (K k:n.links) nodes.get(k).links.remove(key);
        n.group.members.remove(key);
        if (n.links.size()>1) split(n.group);
        else n.group.version=++revision;
        return true;
    }
    // Revisit only the affected component. Removing a bridge may require its entire traversal.
    private void split(Group<K> old) {
        ++revision;
        var queue=new ArrayDeque<Node<K>>();
        for (K key:old.members) {
            Node<K> start=nodes.get(key);
            if (start.group!=old) continue;
            Group<K> part=new Group<>();
            part.version=revision;
            start.group=part;
            queue.add(start);
            while (!queue.isEmpty()) {
                Node<K> n=queue.remove();
                part.members.add(n.key);
                for (K adj:n.links) {
                    var next=nodes.get(adj);
                    if (next.group==old) { next.group=part; queue.add(next); }
                }
            }
        }
    }
    @Override public void close() { if (!nodes.isEmpty()) { nodes.clear(); ++revision; } }
}
