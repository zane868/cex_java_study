package com.zood.cex.asset.service;

import org.aopalliance.intercept.MethodInterceptor;
import org.junit.jupiter.api.Test;
import org.springframework.aop.framework.ProxyFactory;

import static org.junit.jupiter.api.Assertions.assertInstanceOf;

final class CrossChainBridgeServiceProxyTest {

    @Test
    void supportsSpringClassBasedTransactionProxy() {
        CrossChainBridgeService service = new CrossChainBridgeService(null, null, null, null);
        ProxyFactory factory = new ProxyFactory(service);
        factory.setProxyTargetClass(true);
        factory.addAdvice((MethodInterceptor) invocation -> invocation.proceed());

        assertInstanceOf(CrossChainBridgeService.class, factory.getProxy());
    }
}
