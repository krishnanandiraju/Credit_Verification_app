package com.cvp.app.config;

import com.cvp.app.tenancy.TenantBindingDataSource;
import javax.sql.DataSource;
import org.springframework.beans.factory.config.BeanPostProcessor;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class DataSourceConfig {
    @Bean
    static BeanPostProcessor tenantBindingDataSourcePostProcessor() {
        return new BeanPostProcessor() {
            @Override
            public Object postProcessAfterInitialization(Object bean, String name) {
                if (bean instanceof DataSource ds && !(bean instanceof TenantBindingDataSource)) {
                    return new TenantBindingDataSource(ds);
                }
                return bean;
            }
        };
    }
}
