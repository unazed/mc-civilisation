package com.mojang.serialization;
import java.util.function.Function;
public interface Codec<A> extends Encoder<A>, Decoder<A> {
  Codec<java.util.stream.IntStream> INT_STREAM = null;
  Codec<Integer> INT = null;
  default Codec<java.util.List<A>> listOf() { return null; }
  default <S> Codec<S> comapFlatMap(Function<? super A, ? extends DataResult<? extends S>> to, Function<? super S, ? extends A> from) { return null; }
}
