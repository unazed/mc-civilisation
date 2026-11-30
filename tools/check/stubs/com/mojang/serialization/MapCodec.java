package com.mojang.serialization; public abstract class MapCodec<A> extends CompressorHolder implements MapDecoder<A>, MapEncoder<A> { public final Codec<A> codec(){return null;} }
