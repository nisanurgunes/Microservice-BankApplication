package com.bank.accounts.soap;

import org.springframework.boot.web.servlet.ServletRegistrationBean;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.io.ClassPathResource;
import org.springframework.ws.config.annotation.EnableWs;
import org.springframework.ws.transport.http.MessageDispatcherServlet;
import org.springframework.ws.wsdl.wsdl11.DefaultWsdl11Definition;
import org.springframework.xml.xsd.SimpleXsdSchema;

/** SOAP adresi {@code /ws}, sözleşme {@code /ws/statement.wsdl}. */
@EnableWs
@Configuration
public class SoapConfig {

  @Bean
  public ServletRegistrationBean<MessageDispatcherServlet> soapServlet(ApplicationContext context) {
    MessageDispatcherServlet servlet = new MessageDispatcherServlet();
    servlet.setApplicationContext(context);
    servlet.setTransformWsdlLocations(true);
    return new ServletRegistrationBean<>(servlet, "/ws/*");
  }

  @Bean
  public SimpleXsdSchema statementSchema() {
    return new SimpleXsdSchema(new ClassPathResource("ws/statement.xsd"));
  }

  @Bean(name = "statement")
  public DefaultWsdl11Definition statementWsdl(SimpleXsdSchema statementSchema) {
    DefaultWsdl11Definition definition = new DefaultWsdl11Definition();
    definition.setPortTypeName("StatementPort");
    definition.setLocationUri("/ws");
    definition.setTargetNamespace(StatementMessages.NAMESPACE);
    definition.setSchema(statementSchema);
    return definition;
  }
}
