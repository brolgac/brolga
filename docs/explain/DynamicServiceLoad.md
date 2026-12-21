# DynamicServiceLoad

The compiler did not find a class literal for the service type at this `ServiceLoader.load` call, so it cannot decide which providers to include.

Pass a class literal for the service, such as `ServiceLoader.load(PaymentProvider.class)`.

The compiler reads provider lists from the class path when it builds the program. It needs the service type at that point.

For example, `ServiceLoader.load(c)` reports this finding when `c` is chosen while the program runs.
