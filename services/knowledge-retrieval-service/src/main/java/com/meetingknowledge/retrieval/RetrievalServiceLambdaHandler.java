package com.meetingknowledge.retrieval;

import com.amazonaws.serverless.exceptions.ContainerInitializationException;
import com.amazonaws.serverless.proxy.spring.SpringDelegatingLambdaContainerHandler;

/**
 * AWS Lambda entry point (Fase D, Tarea 9 del plan de desacoplamiento): wraps
 * RetrievalServiceApplication's existing DispatcherServlet so it can run behind Lambda without
 * rewriting SearchKnowledgeController/SystemController. Register
 * "com.meetingknowledge.retrieval.RetrievalServiceLambdaHandler::handleRequest" as the function
 * handler - deployment itself (SAM/CDK/Terraform, API Gateway, VPC config for OpenSearch
 * reachability) is out of scope here, see README.md.
 *
 * <p>Not used by local runs (mvn spring-boot:run / java -jar still start the embedded Tomcat via
 * RetrievalServiceApplication.main as before) - this class is only ever invoked by the Lambda
 * runtime.
 */
public class RetrievalServiceLambdaHandler extends SpringDelegatingLambdaContainerHandler {

    public RetrievalServiceLambdaHandler() throws ContainerInitializationException {
        super(RetrievalServiceApplication.class);
    }
}
