package dev.voldechse.replayframework.api.document.node;

/** A scalar: a string, a number or a boolean. */
public sealed interface ValueNode extends Node permits StringNode, NumberNode, BooleanNode {
}
