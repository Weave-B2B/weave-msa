package com.weave.testing;

import org.springframework.aop.framework.ProxyFactory;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.AnnotationTransactionAttributeSource;
import org.springframework.transaction.interceptor.TransactionInterceptor;
import static org.mockito.Mockito.*;

/** DB 없는 테스트에서도 Spring의 실제 트랜잭션 인터셉터를 사용한다. */
public final class ReadTransactionTestSupport {
    private ReadTransactionTestSupport() {}
    public static PlatformTransactionManager manager() {
        var source = new org.springframework.jdbc.datasource.AbstractDataSource() {
            @Override public java.sql.Connection getConnection() throws java.sql.SQLException {
                var connection = mock(java.sql.Connection.class);
                when(connection.getAutoCommit()).thenReturn(true);
                return connection;
            }
            @Override public java.sql.Connection getConnection(String username, String password) throws java.sql.SQLException {
                return getConnection();
            }
        };
        return new DataSourceTransactionManager(source);
    }
    @SuppressWarnings("unchecked")
    public static <T> T proxy(T target, PlatformTransactionManager manager) {
        var factory = new ProxyFactory(target);
        factory.setProxyTargetClass(true);
        factory.addAdvice(new TransactionInterceptor(manager, new AnnotationTransactionAttributeSource()));
        return (T) factory.getProxy();
    }
}
