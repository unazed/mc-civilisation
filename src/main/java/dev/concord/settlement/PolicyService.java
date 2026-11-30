package dev.concord.settlement;

import dev.concord.debug.DebugLog;
import dev.concord.data.Colony;
import dev.concord.data.ConcordData;
import dev.concord.data.Settlement;
import dev.concord.network.AdminSnapshotPayload;
import dev.concord.network.SetPolicyPayload;
import dev.concord.sim.Policies;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.PacketDistributor;

import java.util.Optional;

/** Applies policy changes from the admin menu, for the settlement's owner only. */
public final class PolicyService {
    private PolicyService() {
    }

    public static void handle(ServerPlayer player, SetPolicyPayload p) {
        ConcordData data = ConcordData.get(player.server);
        Optional<Settlement> s = data.settlement(p.settlement());
        Optional<Colony> colony = s.flatMap(st -> data.colony(st.colonyId()));
        if (colony.isEmpty() || !colony.get().owner().equals(player.getUUID())) {
            return;
        }
        if (p.applyToAll()) {
            for (Settlement other : data.settlementsOf(colony.get())) {
                for (Policies.Policy pol : Policies.ALL) {
                    data.setPolicy(other, pol.id(), Policies.get(s.get().policies(), pol));
                }
            }
        } else {
            Policies.byId(p.policy()).filter(pol -> pol.allows(p.option()))
                    .ifPresent(pol -> data.setPolicy(s.get(), pol.id(), p.option()));
        }
        DebugLog.log(player.server, "policy", p.applyToAll()
                ? s.get().name() + "'s policies copied to every settlement of " + colony.get().name()
                : s.get().name() + ": " + p.policy() + " = " + p.option());
        PacketDistributor.sendToPlayer(player, AdminSnapshotPayload.forPlayer(player));
    }
}
