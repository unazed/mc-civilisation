package net.neoforged.bus.api; public interface ICancellableEvent { default void setCanceled(boolean b){} default boolean isCanceled(){return false;} }
