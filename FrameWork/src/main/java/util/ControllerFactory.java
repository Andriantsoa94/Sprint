package util;

import java.lang.reflect.Field;
import java.util.Map;

public class ControllerFactory {

    public static Object getControllerInstance(Class<?> classController, Map<Class<?>, Object> instances, ApplicationContext appContext) throws Exception {
        Object instance = instances.get(classController);
        if (instance != null) {
            return instance;
        }
        synchronized (instances) {
            instance = instances.get(classController);
            if (instance == null) {
                instance = classController.getDeclaredConstructor().newInstance();

                for (Field f : classController.getDeclaredFields()) {
                    if (f.getType() == ApplicationContext.class) {
                        f.setAccessible(true);
                        f.set(instance, appContext);
                    }
                }

                instances.put(classController, instance);
                System.out.println("[MonFramework] Instance creee pour le controleur " + classController.getName());
            }
        }
        return instance;
    }
}