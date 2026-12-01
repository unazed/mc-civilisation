package com.mojang.serialization;
public interface Codec<A> extends Encoder<A>, Decoder<A> {
  Codec<Integer> INT = null; Codec<String> STRING = null; Codec<Long> LONG = null; Codec<Boolean> BOOL = null; Codec<Double> DOUBLE = null; Codec<java.util.stream.IntStream> INT_STREAM = null;
  default Codec<java.util.List<A>> listOf(){return null;}
  default <S> Codec<S> xmap(java.util.function.Function<? super A, ? extends S> to, java.util.function.Function<? super S, ? extends A> from){return null;}
  default <S> Codec<S> comapFlatMap(java.util.function.Function<? super A, ? extends DataResult<? extends S>> to, java.util.function.Function<? super S, ? extends A> from){return null;}
  default MapCodec<A> fieldOf(String n){return null;}
}
