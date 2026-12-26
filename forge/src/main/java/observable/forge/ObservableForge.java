package observable.forge;

import net.neoforged.api.distmarker.Dist;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.loading.FMLEnvironment;
import net.neoforged.neoforge.common.NeoForge;
import observable.Observable;
import observable.client.ObservableClient;

@Mod(Observable.MOD_ID)
public class ObservableForge {
    public ObservableForge() {
        Observable.init();

        if (FMLEnvironment.getDist() == Dist.CLIENT) {
            onClientInit();
        }
    }

    public void onClientInit() {
        ObservableClient.init();
        NeoForge.EVENT_BUS.register(ForgeClientHooks.INSTANCE);
    }
}
