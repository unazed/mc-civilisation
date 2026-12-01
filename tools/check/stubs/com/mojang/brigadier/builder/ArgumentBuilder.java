package com.mojang.brigadier.builder;
public abstract class ArgumentBuilder<S, T extends ArgumentBuilder<S, T>> {
  protected abstract T getThis();
  public T then(ArgumentBuilder<S, ?> a){return getThis();}
  public T executes(com.mojang.brigadier.Command<S> c){return getThis();}
  public T requires(java.util.function.Predicate<S> p){return getThis();}
}
