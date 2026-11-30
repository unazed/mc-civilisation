package com.mojang.serialization;
import java.util.function.Function;
public abstract class DataResult<R> { public abstract <T> DataResult<T> map(Function<? super R, ? extends T> f); }
