package com.zood.cex.matching.infrastructure.messaging;

import com.zood.cex.matching.vo.OrderEvent;

import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.util.Objects;

public final class RabbitOrderEventPublisher implements OrderEventPublisher {
    private final String exchange;
    private final Object connection;
    private final Object channel;
    private final Method basicPublishMethod;
    private final Method waitForConfirmsMethod;
    private final Method closeChannelMethod;
    private final Method closeConnectionMethod;

    public RabbitOrderEventPublisher(String host, int port, String username, String password, String exchange) {
        this.exchange = requireText(exchange, "exchange");
        try {
            Class<?> factoryClass = Class.forName("com.rabbitmq.client.ConnectionFactory");
            Object factory = factoryClass.getConstructor().newInstance();
            factoryClass.getMethod("setHost", String.class).invoke(factory, requireText(host, "host"));
            factoryClass.getMethod("setPort", int.class).invoke(factory, port);
            factoryClass.getMethod("setUsername", String.class).invoke(factory, requireText(username, "username"));
            factoryClass.getMethod("setPassword", String.class).invoke(factory, Objects.requireNonNull(password, "password"));

            this.connection = factoryClass.getMethod("newConnection").invoke(factory);
            this.channel = connection.getClass().getMethod("createChannel").invoke(connection);
            this.channel.getClass().getMethod("exchangeDeclare", String.class, String.class, boolean.class)
                    .invoke(channel, exchange, "topic", true);
            this.channel.getClass().getMethod("confirmSelect").invoke(channel);
            this.basicPublishMethod = channel.getClass().getMethod(
                    "basicPublish",
                    String.class,
                    String.class,
                    Class.forName("com.rabbitmq.client.AMQP$BasicProperties"),
                    byte[].class
            );
            this.waitForConfirmsMethod = channel.getClass().getMethod("waitForConfirms");
            this.closeChannelMethod = channel.getClass().getMethod("close");
            this.closeConnectionMethod = connection.getClass().getMethod("close");
        } catch (ReflectiveOperationException exception) {
            throw new IllegalStateException("amqp-client is required at runtime for RabbitMQ publishing", exception);
        }
    }

    @Override
    public void publish(OrderEvent event) {
        Objects.requireNonNull(event, "event");
        try {
            String routingKey = routingKey(event);
            basicPublishMethod.invoke(channel, exchange, routingKey, null, event.toJson().getBytes(StandardCharsets.UTF_8));
            Boolean confirmed = (Boolean) waitForConfirmsMethod.invoke(channel);
            if (!confirmed) {
                throw new IllegalStateException("RabbitMQ publisher confirm failed for " + routingKey);
            }
        } catch (ReflectiveOperationException exception) {
            throw new IllegalStateException("failed to publish order event to RabbitMQ", exception);
        }
    }

    @Override
    public void close() {
        try {
            closeChannelMethod.invoke(channel);
            closeConnectionMethod.invoke(connection);
        } catch (ReflectiveOperationException exception) {
            throw new IllegalStateException("failed to close RabbitMQ publisher", exception);
        }
    }

    private static String routingKey(OrderEvent event) {
        String symbol = event.symbol();
        return switch (event.type()) {
            case ORDER_ACCEPTED -> "order.created." + symbol;
            case ORDER_CANCELED -> "order.canceled." + symbol;
            case TRADE_EXECUTED -> "trade.created." + symbol;
        };
    }

    private static String requireText(String value, String name) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(name + " must not be blank");
        }
        return value;
    }
}
