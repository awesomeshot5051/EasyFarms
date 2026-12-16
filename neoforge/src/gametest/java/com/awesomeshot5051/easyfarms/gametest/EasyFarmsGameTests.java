package com.awesomeshot5051.easyfarms.gametest;

import com.awesomeshot5051.easyfarms.EasyFarms;
import com.mojang.serialization.MapCodec;
import net.minecraft.core.Holder;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.gametest.framework.GameTestInstance;
import net.minecraft.gametest.framework.TestData;
import net.minecraft.gametest.framework.TestEnvironmentDefinition;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.RegisterGameTestsEvent;

import java.util.List;
import java.util.function.Consumer;

/** Registers the Easy Farms game tests. They run on a real server: ./gradlew :neoforge:runGameTestServer */
@EventBusSubscriber(modid = EasyFarms.MODID)
public final class EasyFarmsGameTests {
    private EasyFarmsGameTests() {
    }

    /** One test: a name and what to do with the helper. A test passes when it calls succeed() or simply returns, and fails when it throws. */
    private static final class FunctionTest extends GameTestInstance {
        private static final MapCodec<FunctionTest> CODEC = MapCodec.unit(() -> {
            throw new UnsupportedOperationException("Easy Farms game tests are not serialised");
        });
        private final Consumer<GameTestHelper> body;

        FunctionTest(TestData<Holder<TestEnvironmentDefinition<?>>> data, Consumer<GameTestHelper> body) {
            super(data);
            this.body = body;
        }

        @Override
        public void run(GameTestHelper helper) {
            body.accept(helper);
            helper.succeed();
        }

        @Override
        public MapCodec<? extends GameTestInstance> codec() {
            return CODEC;
        }

        @Override
        public Component describe() {
            return Component.literal("Easy Farms game test");
        }

        @Override
        protected net.minecraft.network.chat.MutableComponent typeDescription() {
            return Component.literal("Easy Farms");
        }
    }

    @SubscribeEvent
    public static void register(RegisterGameTestsEvent event) {
        // The test classes are on the classpath of every dev run; only the game test server (which sets this) registers them, otherwise
        // the registry sync to a joining client would try to serialise them.
        if (!Boolean.getBoolean("easyfarms.gametest")) return;
        Holder<TestEnvironmentDefinition<?>> env = event.registerEnvironment(EasyFarms.id("default"), new TestEnvironmentDefinition.AllOf(List.of()));
        FarmTests.register((name, ticks, body) -> add(event, env, name, ticks, body));
    }

    static void add(RegisterGameTestsEvent event, Holder<TestEnvironmentDefinition<?>> env, String name, int maxTicks, Consumer<GameTestHelper> body) {
        TestData<Holder<TestEnvironmentDefinition<?>>> data = new TestData<>(env, Identifier.withDefaultNamespace("empty"), maxTicks, 0, true);
        event.registerTest(EasyFarms.id(name), new FunctionTest(data, body));
    }
}
