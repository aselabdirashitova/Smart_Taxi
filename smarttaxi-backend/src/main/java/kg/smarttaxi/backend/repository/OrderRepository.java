package kg.smarttaxi.backend.repository;

import kg.smarttaxi.backend.entity.OrderEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface OrderRepository extends JpaRepository<OrderEntity, Long> {

    Optional<OrderEntity> findByIdAndPassenger_Id(Long id, Long passengerId);

    List<OrderEntity> findAllByPassenger_IdOrderByCreatedAtDesc(Long passengerId);
}
