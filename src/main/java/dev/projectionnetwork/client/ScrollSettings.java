package dev.projectionnetwork.client;

import java.lang.reflect.Method;
import net.fabricmc.loader.api.FabricLoader;

/** Bind only when the optional Item Scroller mod is installed. Read its live toggles. */
final class ScrollSettings {
    private record Option(Object setting,Method getter){
        boolean enabled() throws ReflectiveOperationException {return (boolean)getter.invoke(setting);}
    }
    private static Option option(String group,String field) throws ReflectiveOperationException {
        Object setting=Class.forName("fi.dy.masa.itemscroller.config.Configs$"+group).getField(field).get(null);
        return new Option(setting,setting.getClass().getMethod("getBooleanValue"));
    }
    private record Options(Option main,Option single,Option reversed,Option position){}
    private static final Options OPTIONS=load();
    private static Options load(){
        if(!FabricLoader.getInstance().isModLoaded("itemscroller"))return null;
        try{return new Options(option("Generic","MOD_MAIN_TOGGLE"),option("Toggles","SCROLL_SINGLE"),
                option("Generic","REVERSE_SCROLL_DIRECTION_SINGLE"),option("Generic","SLOT_POSITION_AWARE_SCROLL_DIRECTION"));}
        catch(ReflectiveOperationException | LinkageError e){dev.projectionnetwork.ProjectionNetwork.LOG.warn("Unsupported Item Scroller settings",e);return null;}
    }
    /** Positive deposits, negative withdraws, zero leaves the event to normal paging. */
    static int transfer(boolean warehouse,double delta){
        try{
            if(OPTIONS==null || !OPTIONS.main.enabled() || !OPTIONS.single.enabled())return 0;
            boolean away=delta>0;
            if(OPTIONS.position.enabled() && warehouse)away=!away;
            if(OPTIONS.reversed.enabled())away=!away;
            return away!=warehouse?1:-1;
        }catch(ReflectiveOperationException e){return 0;}
    }
}
