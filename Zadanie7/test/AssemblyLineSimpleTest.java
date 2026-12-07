import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

class AssemblyLineSimpleTest {
    @Test void startsEmpty() throws Exception {
        try (var line = new AssemblyLineFixture(1)) {
            line.closeDeliveries();
            line.stock(0, 0, 0);
        }
    }

    @Test void allRecipes() throws Exception {
        try (var line = new AssemblyLineFixture(8)) {
            line.deliver(ComponentType.GEAR, 3);
            line.deliver(ComponentType.SPRING, 2);
            line.deliver(ComponentType.CRYSTAL, 3);
            line.stock(3, 2, 3);
            line.assemble(ProductType.DRIVE_UNIT);
            line.stock(1, 1, 3);
            line.assemble(ProductType.CONTROL_UNIT);
            line.stock(0, 1, 1);
            line.assemble(ProductType.STABILIZER);
            line.stock(0, 0, 0);
            line.closeDeliveries();
        }
    }

    @Test void waitsForSpace() throws Exception {
        try (var line = new AssemblyLineFixture(7)) {
            int initialCrystals = 2;
            int batch = 4;
            line.deliver(ComponentType.GEAR, 3);
            line.deliver(ComponentType.SPRING, 1);
            line.deliver(ComponentType.CRYSTAL, initialCrystals);
            var delivery = line.startDelivery(ComponentType.CRYSTAL, batch);
            delivery.awaitsOnMonitor();
            line.stock(3, 1, initialCrystals);

            line.assemble(ProductType.STABILIZER);
            delivery.awaitsOnMonitor();
            line.stock(3, 0, initialCrystals - 1);
            line.deliver(ComponentType.SPRING, 1);
            line.assemble(ProductType.DRIVE_UNIT);
            delivery.result();
            int crystalsAfterDelivery = initialCrystals - 1 + batch;
            line.stock(1, 0, crystalsAfterDelivery);
            line.assemble(ProductType.CONTROL_UNIT);
            line.stock(0, 0, crystalsAfterDelivery - 2);
            for (int i = 0; i < crystalsAfterDelivery - 2; i++) {
                line.deliver(ComponentType.SPRING, 1);
                line.assemble(ProductType.STABILIZER);
            }
            line.stock(0, 0, 0);
            line.closeDeliveries();
        }
    }

    @Test void waitsForParts() throws Exception {
        try (var line = new AssemblyLineFixture(5)) {
            line.deliver(ComponentType.GEAR, 1);
            var assembly = line.startAssembly(ProductType.CONTROL_UNIT);
            assembly.awaitsOnMonitor();
            line.stock(1, 0, 0);

            line.deliver(ComponentType.CRYSTAL, 1);
            assembly.awaitsOnMonitor();
            line.stock(1, 0, 1);

            line.deliver(ComponentType.SPRING, 1);
            line.assemble(ProductType.STABILIZER);
            line.stock(1, 0, 0);
            line.deliver(ComponentType.CRYSTAL, 2);
            line.assembled(ProductType.CONTROL_UNIT, assembly.result());
            line.stock(0, 0, 0);
            line.closeDeliveries();
        }
    }

    @Test void competingAssemblers() throws Exception {
        try (var line = new AssemblyLineFixture(3)) {
            var first = line.startAssembly(ProductType.DRIVE_UNIT);
            var second = line.startAssembly(ProductType.DRIVE_UNIT);
            first.awaitsOnMonitor();
            second.awaitsOnMonitor();
            line.deliver(ComponentType.SPRING, 1);
            line.deliver(ComponentType.GEAR, 2);

            var winner = AssemblyLineFixture.Operation.firstCompleted(first, second);
            var other = winner == first ? second : first;
            line.assembled(ProductType.DRIVE_UNIT, winner.result());
            other.awaitsOnMonitor();
            line.stock(0, 0, 0);

            line.deliver(ComponentType.GEAR, 2);
            line.deliver(ComponentType.SPRING, 1);
            line.assembled(ProductType.DRIVE_UNIT, other.result());
            line.stock(0, 0, 0);
            line.closeDeliveries();
        }
    }

    @Test void closesDeliveries() throws Exception {
        try (var line = new AssemblyLineFixture(5)) {
            line.deliver(ComponentType.SPRING, 1);
            line.deliver(ComponentType.CRYSTAL, 1);
            var supplier = line.startDelivery(ComponentType.GEAR, line.capacity);
            var otherSupplier = line.startDelivery(ComponentType.CRYSTAL, line.capacity);
            var assembler = line.startAssembly(ProductType.DRIVE_UNIT);
            var otherAssembler = line.startAssembly(ProductType.CONTROL_UNIT);
            supplier.awaitsOnMonitor();
            otherSupplier.awaitsOnMonitor();
            assembler.awaitsOnMonitor();
            otherAssembler.awaitsOnMonitor();
            line.stock(0, 1, 1);

            line.closeDeliveries();
            supplier.result();
            otherSupplier.result();
            assertNull(assembler.result());
            assertNull(otherAssembler.result());
            line.stock(0, 1, 1);
        }
    }
}
