package com.company.equipment_request_service.event;

 //Единый интерфейс отправки события.
 //Реализация выбирается настройкой app.events.transport.
 // Возврат из метода означает подтверждение брокера
public interface EventTransport {

    String name();

    void publish(String key, String json) throws Exception;
}