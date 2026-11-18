import { Carousel } from "react-responsive-carousel";

const images = [
    "/carousel-1.jpg",
    "/carousel-2.jpg",
    "/carousel-3.jpg",
    "/carousel-4.jpg",
    "/carousel-5.jpg",
];

const carousel = () => (
  <Carousel infiniteLoop showThumbs={false} showStatus={false} autoPlay showIndicators={false}>
      {
          images.map((image, i) => (
              <div key={i}>
                  <img src={import.meta.env.BASE_URL.replace(/\/$/, '') + image} alt={`cute-animal-${i}`} />
              </div>
          ))
      }
  </Carousel>
);

export default carousel;